#!/usr/bin/env python3
"""Build a Patchbay (BML) mod on macOS (docs/sdk/building.md steps 1-8).

Usage:
    python3 tools/build_mod.py <mod-folder> [--install] [--zip] [--check] [--out-dir <dir>]

Flags:
    --install   Copy the built mod folder into the active BML install's mods/ folder.
    --zip       Create a Patchbay Launcher compatible release ZIP (<mod-id>-<version>.zip)
                in <repo>/_releases/ (or next to --out-dir).
    --check     Run BML's offline prepare-mod.sh verifier (expects PREPARE_OK).
"""
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

HOME = Path.home()
PATCHBAY_LAUNCHER = HOME / "Library/Application Support/PatchbayLauncher"
BW_APP = Path("/Applications/Bitwig Studio.app")
BW_JAVA_DIR = BW_APP / "Contents/Java"
BITWIG_JAR = BW_JAVA_DIR / "bitwig.jar"
LIBS_JAR = BW_JAVA_DIR / "libs.jar"
BW_JAVA = BW_APP / "Contents/PlugIns/JavaVM-arm64.bundle/Contents/Home/bin/java"
JAVAC = Path(shutil.which("javac") or "/usr/bin/javac")
JAR_BIN = Path(shutil.which("jar") or "/usr/bin/jar")

SHARED_BUILD_ROOT = Path(__file__).resolve().parents[2] / "_build"


def find_bml_dir() -> Path:
    env_bml = os.environ.get("BML_DIR")
    if env_bml:
        return Path(env_bml).expanduser().resolve()
    current_txt = PATCHBAY_LAUNCHER / "current.txt"
    if current_txt.exists():
        ver = current_txt.read_text(encoding="utf-8").strip()
        candidate = PATCHBAY_LAUNCHER / "installs" / f"BML-{ver}-macos"
        if candidate.exists():
            return candidate
    installs = sorted((PATCHBAY_LAUNCHER / "installs").glob("BML-*-macos"))
    if installs:
        return installs[-1]
    sys.exit("Could not locate BML installation. Set BML_DIR env var.")


def bitwig_version() -> str:
    r = subprocess.run(
        ["/usr/libexec/PlistBuddy", "-c", "Print :CFBundleShortVersionString", str(BW_APP / "Contents/Info.plist")],
        capture_output=True, text=True, check=True,
    )
    return r.stdout.strip()


def run(*args, filter_classfile_warnings=False):
    print("+", " ".join(str(a) for a in args))
    r = subprocess.run([str(a) for a in args], capture_output=True, text=True)
    if filter_classfile_warnings:
        for line in r.stderr.splitlines():
            if "major version 69" in line or "recommended that the compiler" in line:
                continue
            print(line, file=sys.stderr)
        sys.stdout.write(r.stdout)
    else:
        sys.stdout.write(r.stdout)
        sys.stderr.write(r.stderr)
    if r.returncode:
        sys.exit(f"step failed ({r.returncode})")
    return r.stdout


def target_id(t, targets):
    for k, v in targets.items():
        if v == t:
            return k
    if t["kind"] == "class":
        base = t["class"]
    else:
        name = "init" if t["name"] == "<init>" else t["name"]
        base = f'{t["owner"]}.{name}'
    base = re.sub(r"[^A-Za-z0-9_.-]", "", base.replace("/", ".").replace("$", "_"))
    tid, n = base, 2
    while tid in targets:
        tid, n = f"{base}-{n}", n + 1
    targets[tid] = t
    return tid


def finish_manifest(src_manifest, hooks):
    m = json.loads(json.dumps(src_manifest))
    targets = m.setdefault("targets", {})
    m.setdefault("hooks", [])
    for h in hooks.get("hooks", []):
        e = {
            "id": h["id"],
            "target": target_id(h["target"], targets),
            "transform": h["transform"],
        }
        if "returns" in h:
            e["returns"] = h["returns"]
        if "method_from" in h:
            e["method"] = {"from_target": target_id(h["method_from"], targets)}
            e["body"] = {"template": h["body"]}
        if "match" in h:
            mt = h["match"]
            if "target" in mt:
                e["match"] = {
                    "opcode": mt["opcode"],
                    "target": target_id(mt["target"], targets),
                    "occurrence": mt["occurrence"],
                }
            else:
                e["match"] = {k: mt[k] for k in ("opcode", "owner", "name", "descriptor", "occurrence") if k in mt}
        e["bridge"] = h["bridge"]
        m["hooks"].append(e)
    if hooks.get("hook_classes"):
        m["helper"] = {"jar": "helper.jar", "class": hooks["hook_classes"][0]}
    fields = []
    for f in hooks.get("fields", []):
        owner = target_id({"kind": "class", "class": f["owner"]} if isinstance(f["owner"], str) else f["owner"], targets)
        for cls in re.findall(r"L([^;]+);", f["descriptor"]):
            if not cls.startswith("java/"):
                target_id({"kind": "class", "class": cls}, targets)
        fields.append({"id": f["id"], "owner": owner, "name": f["name"], "descriptor": f["descriptor"]})
    if fields:
        m["fields"] = fields
    opens = sorted({target_id(a, targets) for a in hooks.get("access", [])})
    if opens:
        m["opens"] = opens
    order = ["manifest_version", "mod", "built_against", "helper", "targets", "hooks", "fields", "opens"]
    return {k: m[k] for k in order if k in m} | {k: v for k, v in m.items() if k not in order}


def make_zip(mod_out: Path, zip_path: Path):
    zip_path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for p in sorted(mod_out.rglob("*")):
            if p.is_file() and p.name != ".DS_Store":
                arcname = Path(mod_out.name) / p.relative_to(mod_out)
                zf.write(p, arcname)
    print("ZIPPED", zip_path)


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)

    mod = Path(sys.argv[1]).resolve()
    flags = set(sys.argv[2:])
    out_root = None
    if "--out-dir" in sys.argv:
        idx = sys.argv.index("--out-dir")
        out_root = Path(sys.argv[idx + 1]).resolve()

    bml = find_bml_dir()
    kit = bml / "modkit"
    bw_ver = bitwig_version()

    src_manifest = json.loads((mod / "mod.json").read_text(encoding="utf-8"))
    build = json.loads((mod / "build.json").read_text(encoding="utf-8"))
    mod_id = src_manifest["mod"]["id"]
    mod_ver = src_manifest["mod"]["version"]

    repo_root = mod.parent
    work = SHARED_BUILD_ROOT / "work" / mod_id
    out = (out_root / mod_id) if out_root else (repo_root / "_out" / mod_id)
    compile_jar = SHARED_BUILD_ROOT / f"bitwig-{bw_ver}-compile.jar"

    shutil.rmtree(work, ignore_errors=True)
    shutil.rmtree(out, ignore_errors=True)
    (work / "classes").mkdir(parents=True, exist_ok=True)
    out.mkdir(parents=True, exist_ok=True)

    if not compile_jar.exists():
        run(BW_JAVA, "-jar", kit / "bml-modkit.jar", "compile-jar", BITWIG_JAR, compile_jar)

    dep_ids = [d.split("@")[0] for d in build.get("classpath_mods", [])]
    deps = [str(bml / "mods" / d / "helper.jar") for d in dep_ids]
    cp = ":".join([str(compile_jar), str(LIBS_JAR), str(kit / "bml-api.jar")] + deps)
    sources = sorted(str(p) for p in (mod / "src").rglob("*.java"))

    run(
        JAVAC,
        "--release", str(build.get("release", 21)),
        "-proc:none", "-encoding", "UTF-8", "-implicit:none",
        "-sourcepath", mod / "src",
        "-cp", cp,
        "-d", work / "classes",
        *sources,
        filter_classfile_warnings=True,
    )

    run(BW_JAVA, "-jar", kit / "bml-modkit.jar", "finish", work / "classes", work / "hooks.json",
        BITWIG_JAR, LIBS_JAR, *deps)

    for p in (mod / "src").rglob("*"):
        if p.is_file() and p.suffix != ".java":
            dest = work / "classes" / p.relative_to(mod / "src")
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(p, dest)

    run(JAR_BIN, "--create", "--file", out / "helper.jar", "-C", work / "classes", ".")

    hooks = json.loads((work / "hooks.json").read_text(encoding="utf-8"))
    (out / "mod.json").write_text(json.dumps(finish_manifest(src_manifest, hooks), indent=2) + "\n", encoding="utf-8")
    shutil.copy2(mod / "README.md", out / "README.md")

    for extra in ("images", "package"):
        if (mod / extra).exists():
            shutil.copytree(mod / extra, out if extra == "package" else out / extra, dirs_exist_ok=True)

    shutil.copytree(mod / "src", out / "src")
    shutil.copy2(mod / "build.json", out / "build.json")
    print("BUILT", out)

    if "--zip" in flags:
        zip_path = (out_root.parent / "_releases" if out_root else repo_root / "_releases") / f"{mod_id}-{mod_ver}.zip"
        make_zip(out, zip_path)

    if "--install" in flags:
        dest = bml / "mods" / mod_id
        shutil.rmtree(dest, ignore_errors=True)
        shutil.copytree(out, dest)
        print("INSTALLED", dest)

    if "--check" in flags:
        check_dir = work / "check-mods"
        shutil.rmtree(check_dir, ignore_errors=True)
        check_dir.mkdir(parents=True, exist_ok=True)
        shutil.copytree(out, check_dir / mod_id)
        for d in dep_ids:
            shutil.copytree(bml / "mods" / d, check_dir / d)
        run("sh", bml / "loader/prepare-mod.sh", BW_JAVA_DIR, check_dir)


if __name__ == "__main__":
    main()
