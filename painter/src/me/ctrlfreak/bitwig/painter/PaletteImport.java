package me.ctrlfreak.bitwig.painter;

import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

final class PaletteImport {
    static final int CAPACITY = 1_000_000;
    private static final Pattern HEX = Pattern.compile("#([\\da-fA-F]{3,6})\\b");
    private static final HexFormat RGB = HexFormat.of().withUpperCase();
    private static final Pattern MAC_IMAGE = Pattern.compile(".*\\.(heic|heif|avif|webp|icns|jp2|j2k|psd)$",
            Pattern.CASE_INSENSITIVE);
    private static final double NEAR_COLOR_DISTANCE = 0.008;
    private static final int ANALYSIS_SIZE = 384;
    private static final int PIXELATED_SIZE = 24;
    private static final double PHOTO_COLOR_DISTANCE = 0.035;
    private static final double WHITE_COLOR_DISTANCE = 0.040;
    private static final double[] LINEAR = new double[256];

    static {
        for (int i = 0; i < LINEAR.length; i++) {
            double channel = i / 255.0;
            LINEAR[i] = channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
        }
    }

    private PaletteImport() {}

    static String hex(int rgb) {
        return "#" + RGB.toHexDigits(rgb, 6);
    }

    static String encode(List<Integer> colors) {
        return encode(colors, ' ');
    }

    private static String encode(List<Integer> colors, char separator) {
        StringBuilder text = new StringBuilder(colors.size() * 8);
        for (int color : colors) {
            text.append('#');
            RGB.toHexDigits(text, (byte) (color >> 16));
            RGB.toHexDigits(text, (byte) (color >> 8));
            RGB.toHexDigits(text, (byte) color);
            text.append(separator);
        }
        return text.toString();
    }

    static void writeText(Path destination, List<Integer> colors) throws IOException {
        // Generate the complete file alongside the destination before replacing it.
        Path target = destination.toAbsolutePath();
        Path temp = Files.createTempFile(target.getParent(), ".painter-palette-", ".tmp");
        try {
            Files.writeString(temp, encode(colors, '\n'), StandardCharsets.UTF_8);
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static List<Integer> text(String source) {
        List<Integer> colors = new ArrayList<>();
        appendMatches(source, colors);
        return List.copyOf(colors);
    }

    private static void appendMatches(String source, List<Integer> colors) {
        var matcher = HEX.matcher(source);
        while (matcher.find()) {
            if (colors.size() == CAPACITY) {
                throw new IllegalArgumentException("Palette limit is 1,000,000 colours.");
            }
            int start = matcher.start(1);
            int end = matcher.end(1);
            if (end - start <= 4) {
                // Expand CSS shorthand RGB. The fourth digit in #RGBA specifies opacity.
                int r = Character.digit(source.charAt(start), 16) * 17;
                int g = Character.digit(source.charAt(start + 1), 16) * 17;
                int b = Character.digit(source.charAt(start + 2), 16) * 17;
                colors.add(r << 16 | g << 8 | b);
            } else {
                // A five-digit token is treated as RGB with a leading zero.
                colors.add(Integer.parseInt(source, start, end, 16));
            }
        }
    }

    static List<Integer> file(Path path) throws IOException, InterruptedException {
        BufferedImage image = readImage(path);
        if (image == null && MAC_IMAGE.matcher(path.getFileName().toString()).matches()) {
            image = readMacImage(path);
        }
        if (image != null) {
            return image(image);
        }
        List<Integer> colors = new ArrayList<>();
        try (var input = new BufferedInputStream(Files.newInputStream(path))) {
            input.mark(4);
            byte[] prefix = input.readNBytes(4);
            input.reset();
            try (var reader = new BufferedReader(new InputStreamReader(input, textCharset(prefix)))) {
                for (String line; (line = reader.readLine()) != null;) {
                    appendMatches(line, colors);
                }
            }
        }
        return List.copyOf(colors);
    }

    private static Charset textCharset(byte[] bytes) {
        if (bytes.length >= 4) {
            if (bytes[0] == 0 && bytes[1] == 0 && bytes[2] == (byte) 0xFE && bytes[3] == (byte) 0xFF
                    || bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE && bytes[2] == 0 && bytes[3] == 0) {
                return Charset.forName("UTF-32");
            }
        }
        if (bytes.length >= 2 && (bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE
                || bytes[0] == (byte) 0xFE && bytes[1] == (byte) 0xFF)) {
            return StandardCharsets.UTF_16;
        }
        // The reader substitutes invalid UTF-8 bytes. ASCII HEX tokens survive legacy encodings.
        return StandardCharsets.UTF_8;
    }

    private static BufferedImage readImage(Path path) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(path.toFile())) {
            if (input == null) {
                return null;
            }
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage readMacImage(Path path) throws IOException, InterruptedException {
        Path converted = Files.createTempFile("painter-palette-", ".png");
        try {
            Process conversion = new ProcessBuilder("/usr/bin/sips", "-s", "format", "png",
                    path.toAbsolutePath().toString(), "--out", converted.toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                if (conversion.waitFor(20, TimeUnit.SECONDS) && conversion.exitValue() == 0) {
                    return readImage(converted);
                }
                throw new IOException("Could not decode this image.");
            } finally {
                if (conversion.isAlive()) {
                    conversion.destroyForcibly();
                }
            }
        } finally {
            Files.deleteIfExists(converted);
        }
    }

    static List<Integer> image(BufferedImage image) {
        List<Lab> whites = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();
        for (int rgb : imageColors(image)) {
            Lab lab = Lab.of(rgb);
            if (lab.l >= 0.97 && lab.chroma() <= 0.035) {
                // Compare white tints only with other retained white tints, never with the next ramp step.
                if (whites.stream().anyMatch(white ->
                        lab.distanceSquared(white) <= WHITE_COLOR_DISTANCE * WHITE_COLOR_DISTANCE)) {
                    continue;
                }
                whites.add(lab);
            }
            colors.add(rgb);
        }
        return List.copyOf(colors);
    }

    private static List<Integer> imageColors(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        int matte = sharedCornerColor(image);
        boolean compact = width <= 16 && height <= 16;
        if (!compact && (matte < 0 || !hasFlatForeground(image, matte))) {
            return reducedPalette(image);
        }
        Map<Integer, Swatch> exact = new HashMap<>();
        boolean[] occupiedRows = new boolean[height];
        int[] previous = new int[width];
        int[] row = new int[width];
        long opaqueForeground = 0;
        long solidForeground = 0;
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) {
                int rgb = opaqueRgb(row[x]);
                row[x] = rgb;
                if (rgb < 0) {
                    continue;
                }
                Swatch swatch = exact.get(rgb);
                if (swatch == null) {
                    swatch = new Swatch(rgb, x, y);
                    exact.put(rgb, swatch);
                }
                swatch.pixels++;
                if (rgb == matte) {
                    continue;
                }
                opaqueForeground++;
                if (x > 0 && y > 0 && row[x - 1] == rgb && previous[x] == rgb && previous[x - 1] == rgb) {
                    solidForeground++;
                    occupiedRows[y] = true;
                    if (swatch.solidY < 0) {
                        swatch.solidX = x;
                        swatch.solidY = y;
                    }
                }
            }
            int[] spare = previous;
            previous = row;
            row = spare;
        }

        boolean sheet = !compact && opaqueForeground > 0 && solidForeground >= 0.95 * opaqueForeground;
        if (!compact && !sheet) {
            return reducedPalette(image);
        }
        List<Swatch> candidates = exact.values().stream()
                .filter(swatch -> !sheet || swatch.rgb != matte && swatch.solidY >= 0)
                .sorted(Comparator.comparingInt((Swatch swatch) -> swatch.pixels).reversed()
                        .thenComparingInt(swatch -> swatch.firstY).thenComparingInt(swatch -> swatch.firstX))
                .toList();
        List<Swatch> colors = mergeNearby(candidates, NEAR_COLOR_DISTANCE);
        if (sheet) {
            int[] band = new int[height];
            for (int y = 1; y < height; y++) {
                band[y] = band[y - 1] + (occupiedRows[y] && !occupiedRows[y - 1] ? 1 : 0);
            }
            // Read the original ramps left to right, then move to the next band of swatches.
            colors.sort(Comparator.comparingInt((Swatch swatch) -> band[swatch.solidY])
                    .thenComparingInt(swatch -> swatch.solidX).thenComparingInt(swatch -> swatch.solidY));
        } else {
            colors.sort(Comparator.comparingInt((Swatch swatch) -> swatch.firstY).thenComparingInt(swatch -> swatch.firstX));
        }
        return colors.stream().map(swatch -> swatch.rgb).toList();
    }

    private static boolean hasFlatForeground(BufferedImage image, int matte) {
        // Sample before allocating an exact histogram for what may be a large photo.
        int foreground = 0;
        int solid = 0;
        int stride = Math.max(1, Math.max(image.getWidth(), image.getHeight()) / 128);
        for (int y = 1; y < image.getHeight(); y += stride) {
            for (int x = 1; x < image.getWidth(); x += stride) {
                int rgb = opaqueRgb(image.getRGB(x, y));
                if (rgb >= 0 && rgb != matte) {
                    foreground++;
                    if (rgb == opaqueRgb(image.getRGB(x - 1, y)) && rgb == opaqueRgb(image.getRGB(x, y - 1))) {
                        solid++;
                    }
                }
            }
        }
        return foreground == 0 || solid >= foreground * 0.95;
    }

    private static List<Integer> reducedPalette(BufferedImage image) {
        Raster raster = Raster.reduce(image);
        List<Integer> columns = raster.edges(true);
        List<Integer> rows = raster.edges(false);
        if (columns.size() >= 4 && rows.size() >= 4) {
            List<Integer> grid = raster.grid(columns, rows);
            if (!grid.isEmpty()) {
                return grid;
            }
        }

        // Each large pixel votes for its dominant posterized colour. Merge perceptually similar pixels.
        int longest = Math.max(raster.width, raster.height);
        int nx = Math.clamp(Math.round((float) raster.width * PIXELATED_SIZE / longest), 1, raster.width);
        int ny = Math.clamp(Math.round((float) raster.height * PIXELATED_SIZE / longest), 1, raster.height);
        Map<Integer, Swatch> votes = new HashMap<>();
        for (int y = 0; y < ny; y++) {
            for (int x = 0; x < nx; x++) {
                Tile tile = raster.tile(x * raster.width / nx, y * raster.height / ny,
                        (x + 1) * raster.width / nx, (y + 1) * raster.height / ny, true);
                if (tile.rgb >= 0) {
                    votes.computeIfAbsent(tile.rgb, color -> new Swatch(color, 0, 0)).pixels++;
                }
                if (tile.accent >= 0) {
                    votes.computeIfAbsent(tile.accent, color -> new Swatch(color, 0, 0)).pixels++;
                }
            }
        }
        List<Swatch> colors = mergeNearby(votes.values().stream()
                .sorted(Comparator.comparingInt((Swatch color) -> color.pixels).reversed()
                        .thenComparingInt(color -> color.rgb))
                .toList(), PHOTO_COLOR_DISTANCE);
        colors.sort(Comparator.comparingInt((Swatch color) -> color.lab.hueFamily())
                .thenComparing(Comparator.comparingDouble((Swatch color) -> color.lab.l).reversed()));
        return colors.stream().map(color -> color.rgb).toList();
    }

    private record Tile(int rgb, boolean flat, int accent) {}

    private record Raster(int width, int height, int[] pixels) {
        static Raster reduce(BufferedImage image) {
            int sourceWidth = image.getWidth();
            int sourceHeight = image.getHeight();
            int longest = Math.max(sourceWidth, sourceHeight);
            int width = Math.clamp(Math.round((float) sourceWidth * ANALYSIS_SIZE / longest), 1, sourceWidth);
            int height = Math.clamp(Math.round((float) sourceHeight * ANALYSIS_SIZE / longest), 1, sourceHeight);
            int[] colors = new int[width * height];
            int[] row = new int[sourceWidth];
            int[] columns = new int[sourceWidth];
            for (int x = 0; x < sourceWidth; x++) {
                columns[x] = (int) ((long) x * width / sourceWidth);
            }
            // Area averaging performs a small box blur while resizing, suppressing JPEG ringing.
            for (int y = 0; y < height; y++) {
                ColourSum[] sums = new ColourSum[width];
                Arrays.setAll(sums, ignored -> new ColourSum());
                int from = (int) (((long) y * sourceHeight + height - 1) / height);
                int to = (int) (((long) (y + 1) * sourceHeight + height - 1) / height);
                for (int sy = from; sy < to; sy++) {
                    image.getRGB(0, sy, sourceWidth, 1, row, 0, sourceWidth);
                    for (int sx = 0; sx < sourceWidth; sx++) {
                        int rgb = opaqueRgb(row[sx]);
                        if (rgb >= 0) {
                            sums[columns[sx]].add(rgb);
                        }
                    }
                }
                for (int x = 0; x < width; x++) {
                    colors[y * width + x] = sums[x].rgb();
                }
            }
            return new Raster(width, height, colors);
        }

        List<Integer> edges(boolean vertical) {
            int length = vertical ? width : height;
            int across = vertical ? height : width;
            int gap = Math.max(7, length / 55);
            double[] score = new double[length];
            for (int p = gap; p < length - gap; p++) {
                int hits = 0;
                long contrast = 0;
                for (int q = 0; q < across; q++) {
                    int left = vertical ? pixels[q * width + p - 2] : pixels[(p - 2) * width + q];
                    int right = vertical ? pixels[q * width + p + 1] : pixels[(p + 1) * width + q];
                    if (left >= 0 && right >= 0) {
                        int delta = difference(left, right);
                        if (delta >= 15) {
                            hits++;
                            contrast += delta;
                        }
                    }
                }
                if (hits * 10 >= across * 6) {
                    score[p] = (double) contrast / across;
                }
            }
            List<Integer> boundaries = new ArrayList<>();
            boundaries.add(0);
            for (int p = gap; p < length - gap; p++) {
                if (score[p] < 13) {
                    continue;
                }
                int peak = p;
                // Pick one edge from each band of strong responses.
                while (p + 1 < length - gap && score[p + 1] >= 13) {
                    p++;
                    if (score[p] > score[peak]) {
                        peak = p;
                    }
                }
                int last = boundaries.getLast();
                if (peak - last >= gap) {
                    boundaries.add(peak);
                } else if (last > 0 && score[peak] > score[last]) {
                    boundaries.set(boundaries.size() - 1, peak);
                }
            }
            boundaries.add(length);
            return boundaries;
        }

        List<Integer> grid(List<Integer> columns, List<Integer> rows) {
            int cells = (columns.size() - 1) * (rows.size() - 1);
            LinkedHashSet<Integer> colors = new LinkedHashSet<>();
            int flat = 0;
            // Keep each table column together, top to bottom, even when adjacent columns have similar shades.
            for (int x = 1; x < columns.size(); x++) {
                int left = columns.get(x - 1);
                int right = columns.get(x);
                int dx = (right - left) / 4;
                for (int y = 1; y < rows.size(); y++) {
                    int top = rows.get(y - 1);
                    int bottom = rows.get(y);
                    int dy = (bottom - top) / 4;
                    Tile tile = tile(left + dx, top + dy, right - dx, bottom - dy, false);
                    if (tile.flat) {
                        flat++;
                    }
                    if (tile.rgb >= 0) {
                        colors.add(tile.rgb);
                    }
                }
            }
            return flat * 10 >= cells * 9 ? List.copyOf(colors) : List.of();
        }

        Tile tile(int left, int top, int right, int bottom, boolean findAccent) {
            Map<Integer, ColourSum> bins = new HashMap<>();
            int count = 0;
            for (int y = top; y < bottom; y++) {
                for (int x = left; x < right; x++) {
                    int rgb = pixels[y * width + x];
                    if (rgb >= 0) {
                        int key = rgb & 0xF0F0F0; // Posterize for voting, then return the winning group's mean RGB.
                        bins.computeIfAbsent(key, ignored -> new ColourSum()).add(rgb);
                        count++;
                    }
                }
            }
            if (count == 0) {
                return new Tile(-1, false, -1);
            }
            ColourSum mode = bins.values().stream().max(Comparator.comparingInt((ColourSum sum) -> sum.count)
                    .thenComparingInt(ColourSum::rgb)).orElseThrow();
            int rgb = mode.rgb();
            int near = 0;
            int accent = -1;
            double bestChroma = findAccent ? Math.max(0.09, Lab.of(rgb).chroma() + 0.04) : 1;
            for (ColourSum bin : bins.values()) {
                int candidate = bin.rgb();
                if (difference(candidate, rgb) <= 24) {
                    near += bin.count;
                }
                if (findAccent && bin.count >= 2 && bin.count * 100 >= count * 14) {
                    double chroma = Lab.of(candidate).chroma();
                    if (chroma > bestChroma) {
                        accent = candidate;
                        bestChroma = chroma;
                    }
                }
            }
            return new Tile(rgb, near * 10 >= count * 9, accent);
        }
    }

    private static int difference(int first, int second) {
        return Math.abs((first >> 16) - (second >> 16))
                + Math.abs((first >> 8 & 255) - (second >> 8 & 255))
                + Math.abs((first & 255) - (second & 255));
    }

    private static final class ColourSum {
        private long red;
        private long green;
        private long blue;
        private int count;

        void add(int rgb) {
            red += rgb >> 16;
            green += rgb >> 8 & 255;
            blue += rgb & 255;
            count++;
        }

        int rgb() {
            if (count == 0) {
                return -1;
            }
            int half = count / 2;
            return (int) ((red + half) / count) << 16 | (int) ((green + half) / count) << 8
                    | (int) ((blue + half) / count);
        }
    }

    private static int opaqueRgb(int pixel) {
        return pixel >>> 24 >= 128 ? pixel & 0xFFFFFF : -1;
    }

    private static int sharedCornerColor(BufferedImage image) {
        int right = image.getWidth() - 1;
        int bottom = image.getHeight() - 1;
        int first = opaqueRgb(image.getRGB(0, 0));
        return first == opaqueRgb(image.getRGB(right, 0)) && first == opaqueRgb(image.getRGB(0, bottom))
                && first == opaqueRgb(image.getRGB(right, bottom)) ? first : -1;
    }

    private static List<Swatch> mergeNearby(List<Swatch> candidates, double distance) {
        Map<Integer, List<Lab>> cells = new HashMap<>();
        List<Swatch> kept = new ArrayList<>();
        for (Swatch swatch : candidates) {
            Lab lab = Lab.of(swatch.rgb);
            int l = cell(lab.l, distance);
            int a = cell(lab.a, distance);
            int b = cell(lab.b, distance);
            if (!hasNearColor(cells, lab, l, a, b, distance * distance)) {
                swatch.lab = lab;
                kept.add(swatch);
                cells.computeIfAbsent(cellKey(l, a, b), ignored -> new ArrayList<>()).add(lab);
            }
        }
        return kept;
    }

    private static boolean hasNearColor(Map<Integer, List<Lab>> cells, Lab lab, int l, int a, int b, double distanceSquared) {
        // Only retained colours can suppress a swatch. Chaining through discarded colours would erase ramps.
        for (int li = l - 1; li <= l + 1; li++) {
            for (int ai = a - 1; ai <= a + 1; ai++) {
                for (int bi = b - 1; bi <= b + 1; bi++) {
                    List<Lab> neighbours = cells.get(cellKey(li, ai, bi));
                    if (neighbours != null) {
                        for (Lab kept : neighbours) {
                            if (lab.distanceSquared(kept) <= distanceSquared) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    private static int cell(double value, double distance) {
        return (int) Math.floor(value / distance) + 128;
    }

    private static int cellKey(int l, int a, int b) {
        return l << 16 | a << 8 | b;
    }

    private record Lab(double l, double a, double b) {
        static Lab of(int rgb) {
            double r = LINEAR[rgb >> 16];
            double g = LINEAR[(rgb >> 8) & 255];
            double b = LINEAR[rgb & 255];
            double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
            double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
            double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
            return new Lab(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
                    1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
                    0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s);
        }

        int hueFamily() {
            if (chroma() < 0.025) {
                return 12;
            }
            return Math.floorMod((int) Math.floor((Math.toDegrees(Math.atan2(b, a)) + 15) / 30), 12);
        }

        double chroma() {
            return Math.hypot(a, b);
        }

        double distanceSquared(Lab other) {
            double dl = l - other.l;
            double da = a - other.a;
            double db = b - other.b;
            return dl * dl + da * da + db * db;
        }
    }

    private static final class Swatch {
        final int rgb;
        final int firstX;
        final int firstY;
        int pixels;
        int solidX;
        int solidY = -1;
        Lab lab;

        Swatch(int rgb, int firstX, int firstY) {
            this.rgb = rgb;
            this.firstX = firstX;
            this.firstY = firstY;
        }
    }
}
