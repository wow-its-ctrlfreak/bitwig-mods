package me.ctrlfreak.bitwig.showtimeofselection;

import bitwig.obf.BVh;  // Functional listener for Bitwig observable values (lUw)
import bitwig.obf.Hc;   // Loop range object (cGX = start beats, WCx = duration beats)
import bitwig.obf.Ihy;  // Transport interface (playhead, playStart, isPlaying, beats<->seconds tempo map)
import bitwig.obf.Kc3;  // Selection model (Object vs Time Selection; owns an LTT time_selection)
import bitwig.obf.LTT;  // Time Selection range object (Nr = from_time, Dmn = to_time in beats)
import bitwig.obf.TBa;  // Arranger loop controller (enabled flag + range)
import bitwig.obf.VKN;  // Arranger interface returned by esF.stE()
import bitwig.obf.aCX;  // Top transport toolbar widget
import bitwig.obf.aCy;  // Project UI context passed on toolbar attach/detach
import bitwig.obf.bgn;  // Native bars.beats.sixteenths.ticks formatter
import bitwig.obf.cfm;  // Shrink/stretch layout sizing policy
import bitwig.obf.dAu;  // Widget state enum (dAu.sxw = NORMAL)
import bitwig.obf.dPN;  // Value formatter interface
import bitwig.obf.dXW;  // Box layout container (FUU = HBox, cyM = VBox)
import bitwig.obf.dXZ;  // Stack/switcher container (shows one child widget by index)
import bitwig.obf.doR;  // Padding/margin wrapper widget
import bitwig.obf.dse;  // SVG icon widget (loads from Bitwig's Resources/icons/)
import bitwig.obf.dvK;  // Text truncation mode enum (dvK.sxw = no ellipsis truncation)
import bitwig.obf.dwm;  // Text label widget
import bitwig.obf.dws;  // Base UI widget class
import bitwig.obf.eil;  // Transport Display numeric style (font, colors, padding)
import bitwig.obf.elm;  // Dynamic theme color interface
import bitwig.obf.elx;  // Dynamic theme font interface
import bitwig.obf.fp;   // Time signature timeline
import bitwig.obf.lUw;  // Observable value interface (getValue / addListener / removeListener)
import bitwig.obf.rq3;  // Beat-time display resolution enum
import bitwig.obf.vTh;  // Arranger / view controller (implements VKN); holds all 5 Kc3 selection models
import bml.api.Arg;
import bml.api.At;
import bml.api.Bml;
import bml.api.Hook;
import bml.api.Return;
import bml.api.Settings;
import bml.api.This;
import com.bitwig.base.geom.u3l; // Alignment enum (u3l.VWV = right-aligned)
import com.bitwig.flt.document.core.iface.esF; // Project document interface

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Patchbay (BML) mod: replaces Bitwig's transport time display when either a Time Selection
 * is active or the Arranger Loop is enabled, using Bitwig's own tempo-map integrator so all
 * BPM changes and automation curves are accounted for accurately.
 *
 * Strategy: instead of mutating Bitwig's interactive numeric fields, we wrap the stock
 * transport block in a native dXZ switcher:
 *   index 0 -> stock Bitwig transport display (untouched, fully interactive)
 *   index 1 -> our custom read-only display ([orange icon] | [orange bars / time])
 */
public final class SelectionTimeMod {
    private static final Bml.Mod MOD = Bml.mod("show-time-of-selection");

    private static final String KEY_SHOW_TIME_SELECTION = "showTimeSelection";
    private static final String KEY_SHOW_LOOP_TIME = "showLoopTime";
    private static final String KEY_SWITCH_BARS_ROW = "switchBarsRow";
    private static final String KEY_NEGATIVE_BEFORE_LOOP = "negativeBeforeLoop";
    private static final String KEY_ORANGE_ACCENT_TEXT = "orangeAccentText";

    // Passes arguments from @Hook(ENTRY) to @Hook(WRAP_RETURN) safely without relying on
    // JVM local slots staying live at the return instruction (avoids Bad local variable type).
    private static final ThreadLocal<PendingBuild> PENDING = new ThreadLocal<>();

    // Active DisplayController per transport toolbar instance (one per open project window).
    private static final Map<aCX, DisplayController> CONTROLLERS =
            Collections.synchronizedMap(new IdentityHashMap<>());

    private SelectionTimeMod() {
    }

    // --- Settings accessors (bound to Settings -> Mods -> Time of Selection) ---

    public static boolean isShowTimeSelection() {
        return getBool(KEY_SHOW_TIME_SELECTION, true);
    }

    public static void setShowTimeSelection(boolean value) {
        putBool(KEY_SHOW_TIME_SELECTION, value);
    }

    public static boolean isShowLoopTime() {
        return getBool(KEY_SHOW_LOOP_TIME, true);
    }

    public static void setShowLoopTime(boolean value) {
        putBool(KEY_SHOW_LOOP_TIME, value);
    }

    public static boolean isSwitchBarsRow() {
        return getBool(KEY_SWITCH_BARS_ROW, true);
    }

    public static void setSwitchBarsRow(boolean value) {
        putBool(KEY_SWITCH_BARS_ROW, value);
    }

    public static boolean isNegativeBeforeLoop() {
        return getBool(KEY_NEGATIVE_BEFORE_LOOP, true);
    }

    public static void setNegativeBeforeLoop(boolean value) {
        putBool(KEY_NEGATIVE_BEFORE_LOOP, value);
    }

    public static boolean isOrangeAccentText() {
        return getBool(KEY_ORANGE_ACCENT_TEXT, true);
    }

    public static void setOrangeAccentText(boolean value) {
        putBool(KEY_ORANGE_ACCENT_TEXT, value);
    }

    private static boolean getBool(String key, boolean fallback) {
        try {
            Settings settings = MOD.settings();
            return settings != null ? settings.getBoolean(key, fallback) : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static void putBool(String key, boolean value) {
        try {
            Settings settings = MOD.settings();
            if (settings != null) {
                settings.putBoolean(key, value);
            }
        } catch (Throwable t) {
            MOD.log("Failed to save setting " + key, t);
        }
        refreshAll();
    }

    private static void refreshAll() {
        List<DisplayController> snapshot;
        synchronized (CONTROLLERS) {
            snapshot = new ArrayList<>(CONTROLLERS.values());
        }
        for (DisplayController controller : snapshot) {
            try {
                controller.refresh();
            } catch (Throwable t) {
                MOD.log("Error refreshing display controller", t);
            }
        }
    }

    // --- BML Hooks into aCX (Bitwig 6.1.10 top transport toolbar) ---

    /** Captures (toolbar, doc, transport) before Bitwig builds the transport time block. */
    @Hook(
            id = "capture-transport-display-args",
            target = aCX.class,
            method = "sxw(Lcom/bitwig/flt/document/core/iface/esF;LIhy;LdPN;)Ldws;",
            at = At.ENTRY
    )
    public static void onBuildTransportDisplayEntry(
            @This aCX toolbar,
            @Arg(0) esF doc,
            @Arg(1) Ihy transport,
            @Arg(2) dPN beatFormatter
    ) {
        PENDING.set(new PendingBuild(toolbar, doc, transport, beatFormatter));
    }

    /** Wraps the returned stock transport time block in our dXZ switcher. */
    @Hook(
            id = "wrap-transport-display",
            target = aCX.class,
            method = "sxw(Lcom/bitwig/flt/document/core/iface/esF;LIhy;LdPN;)Ldws;",
            at = At.WRAP_RETURN
    )
    public static dws onBuildTransportDisplayReturn(@Return dws originalWidget) {
        PendingBuild build = PENDING.get();
        PENDING.remove();
        if (build == null || originalWidget == null) {
            return originalWidget;
        }
        try {
            DisplayController existing = CONTROLLERS.remove(build.toolbar);
            if (existing != null) {
                existing.dispose();
            }
            DisplayController controller = new DisplayController(
                    build.toolbar,
                    build.doc,
                    build.transport,
                    originalWidget
            );
            CONTROLLERS.put(build.toolbar, controller);
            return controller.rootWidget();
        } catch (Throwable t) {
            MOD.log("Failed to wrap transport display, falling back to stock", t);
            return originalWidget;
        }
    }

    /**
     * Cleans up observable listeners when a toolbar is permanently disposed.
     * Note: aCX.oUy(aCy) is also called on project tab switches, so we only dispose if
     * toolbar.L_() reports the widget itself is actually being destroyed.
     */
    @Hook(
            id = "cleanup-transport-display",
            target = aCX.class,
            method = "oUy(LaCy;)V",
            at = At.ENTRY
    )
    public static void onToolbarDetached(@This aCX toolbar, @Arg(0) aCy projectUi) {
        DisplayController controller = CONTROLLERS.get(toolbar);
        if (controller != null && toolbar.L_()) {
            CONTROLLERS.remove(toolbar);
            try {
                controller.dispose();
            } catch (Throwable t) {
                MOD.log("Error disposing transport display controller", t);
            }
        }
    }

    private record PendingBuild(aCX toolbar, esF doc, Ihy transport, dPN beatFormatter) {
    }

    /**
     * Owns the custom transport overlay widget and all observable subscriptions for one toolbar.
     */
    private static final class DisplayController {
        private static final int ICON_LOOP = 0;
        private static final int ICON_TIME_SEL = 1;

        private final esF doc;
        private final Ihy transport;
        private final dXZ switcher;     // 0 = stock display, 1 = our customBox
        private final dXZ iconSwitcher; // 0 = loop.svg, 1 = tools/time_selection.svg
        private final dwm topLabel;     // bars.beats.sixteenths.ticks row
        private final dwm bottomLabel;  // M:SS.mmm row
        private final elm digitColor;   // normal transport digit color
        private final elm accentOrange; // Bitwig transport orange accent (matches loop/selection icon)
        private final List<Kc3> selectionModels = new ArrayList<>();
        private final List<Subscription> subscriptions = new ArrayList<>();

        private Kc3 lastChangedSelection = null;
        private boolean loopShowingDuration = true;
        private boolean disposed = false;

        DisplayController(aCX toolbar, esF doc, Ihy transport, dws stockWidget) {
            this.doc = doc;
            this.transport = transport;

            // Pull exact font, normal digit color, orange accent, and right padding from Bitwig's theme
            eil transportStyle = toolbar.o1j().vJH().Skw();
            elx font = transportStyle.Nr();
            this.digitColor = transportStyle.sxw(dAu.sxw).Nr();
            this.accentOrange = transportStyle.QOQ();

            this.topLabel = dwm.gou(padSeparators("1.1.1.00"));
            this.topLabel.PDZ(dvK.sxw); // disable "..." ellipsis truncation
            this.topLabel.sxw(font);
            this.topLabel.oUy(this.accentOrange);
            this.topLabel.sxw(u3l.VWV); // right-align

            this.bottomLabel = dwm.gou(padSeparators("0:00.000"));
            this.bottomLabel.PDZ(dvK.sxw);
            this.bottomLabel.sxw(font);
            this.bottomLabel.oUy(this.accentOrange);
            this.bottomLabel.sxw(u3l.VWV);

            dse loopIcon = dse.sxw("loop.svg");
            loopIcon.sxw(this.accentOrange);

            dse timeSelIcon = dse.sxw("tools/time_selection.svg");
            timeSelIcon.sxw(this.accentOrange);

            this.iconSwitcher = dXZ.MdY();
            this.iconSwitcher.gou(true);
            this.iconSwitcher.gs(loopIcon);
            this.iconSwitcher.gs(timeSelIcon);
            this.iconSwitcher.sxw(ICON_LOOP);

            // Match stock transport right padding and vertical spacing to prevent pixel-jumping
            int rightPad = transportStyle.bDu();
            dXW numbersCol = dXW.cyM(0);
            numbersCol.cyM(1.0f);
            numbersCol.a_(cfm.sxw());
            numbersCol.oUy(4L);
            numbersCol.gs(doR.sxw(this.topLabel, 0, rightPad, 0, 0));
            numbersCol.dmb();
            numbersCol.gs(doR.sxw(this.bottomLabel, 0, rightPad, 0, 0));
            numbersCol.oUy(5L);

            // Layout: [orange icon centered vertically] <--spacer--> [right-aligned orange bars/time]
            dXW customBox = dXW.FUU(5);
            customBox.cyM(0.5f);
            customBox.gs(this.iconSwitcher);
            customBox.dmb();
            customBox.gs(numbersCol);

            this.switcher = dXZ.MdY();
            this.switcher.gou(true);
            this.switcher.gs(stockWidget);
            this.switcher.gs(customBox);
            this.switcher.sxw(0);

            subscribeAll();
            refresh();
        }

        dws rootWidget() {
            return this.switcher;
        }

        private void subscribeAll() {
            // Moving the cursor on Stop switches active Loop display from full duration to cursor offset
            BVh onCursorMoved = event -> {
                this.loopShowingDuration = false;
                refresh();
            };
            // Toggling or resizing the Loop switches Stop display back to full Loop duration
            BVh onLoopChanged = event -> {
                this.loopShowingDuration = true;
                refresh();
            };
            BVh onGenericChanged = event -> refresh();

            subscribe(this.transport.rnQ(), onCursorMoved);    // playhead beats (Play)
            subscribe(this.transport.WCx(), onCursorMoved);    // play start marker beats (Stop cursor)
            subscribe(this.transport.xbu(), onGenericChanged); // playhead seconds (also fires on BPM edits)
            subscribe(this.transport.DjA(), onGenericChanged); // play start seconds
            subscribe(this.transport.ugg(), onGenericChanged); // isPlaying
            subscribe(this.doc.wjt(), onGenericChanged);       // master recording active

            TBa loop = this.transport.HS2();
            if (loop != null) {
                subscribe(loop.BEU(), onLoopChanged); // isArrangerLoopEnabled
                Hc range = loop.z31();
                if (range != null) {
                    subscribe(range.cGX(), onLoopChanged); // loop start
                    subscribe(range.WCx(), onLoopChanged); // loop duration
                }
            }

            collectSelectionModels();
            for (Kc3 sel : this.selectionModels) {
                BVh onSelChanged = event -> {
                    this.lastChangedSelection = sel;
                    refresh();
                };
                subscribe(sel.oWP(), onSelChanged); // isTimeSelection active flag
                LTT timeSel = sel.KBl();
                if (timeSel != null) {
                    subscribe(timeSel.cAX(), onSelChanged); // from_time (beats)
                    subscribe(timeSel.beK(), onSelChanged); // to_time (beats)
                }
            }
        }

        /** Collects all 5 selection models in vTh so Time Selection works in Arranger & Detail editors. */
        private void collectSelectionModels() {
            try {
                VKN arranger = this.doc.stE();
                if (arranger instanceof vTh dbp) {
                    addSelectionModel(dbp.MEj()); // Arranger
                    addSelectionModel(dbp.NlN()); // Detail / Note editor
                    addSelectionModel(dbp.voz()); // Detail / Audio editor
                    addSelectionModel(dbp.rTt()); // Secondary editor
                    addSelectionModel(dbp.cGX()); // Automation / Clip editor
                }
            } catch (Throwable t) {
                MOD.log("Failed to collect selection models", t);
            }
        }

        private void addSelectionModel(Kc3 sel) {
            if (sel != null && !this.selectionModels.contains(sel)) {
                this.selectionModels.add(sel);
            }
        }

        private void subscribe(lUw observable, BVh listener) {
            if (observable != null) {
                try {
                    observable.addListener(listener);
                    this.subscriptions.add(new Subscription(observable, listener));
                } catch (Throwable t) {
                    MOD.log("Failed to subscribe to observable", t);
                }
            }
        }

        void dispose() {
            this.disposed = true;
            for (Subscription sub : this.subscriptions) {
                try {
                    sub.observable.removeListener(sub.listener);
                } catch (Throwable ignored) {
                }
            }
            this.subscriptions.clear();
        }

        /** Returns the most recently updated non-empty Time Selection, or scans all editors. */
        private LTT findActiveTimeSelection() {
            if (this.lastChangedSelection != null) {
                LTT active = activeTimeSelOf(this.lastChangedSelection);
                if (active != null) {
                    return active;
                }
            }
            for (Kc3 sel : this.selectionModels) {
                LTT active = activeTimeSelOf(sel);
                if (active != null) {
                    return active;
                }
            }
            return null;
        }

        private static LTT activeTimeSelOf(Kc3 sel) {
            try {
                if (sel != null && sel.OsS()) {
                    LTT timeSel = sel.KBl();
                    if (timeSel != null && timeSel.Dmn() > timeSel.Nr() + 1e-9) {
                        return timeSel;
                    }
                }
            } catch (Throwable ignored) {
            }
            return null;
        }

        /**
         * Core state machine:
         *  0. Master recording active -> never override, show stock display.
         *  1. Non-empty Time Selection (Stop or Play) -> show selection duration + Time Selection icon.
         *  2. Active Loop (Play) -> show elapsed time from loop start + Loop icon.
         *  3. Active Loop (Stop) -> show full loop duration (or cursor offset if cursor moved) + Loop icon.
         *  4. Otherwise -> show stock display.
         */
        void refresh() {
            if (this.disposed) {
                return;
            }
            try {
                if (Boolean.TRUE.equals(this.doc.wjt().getValue())) {
                    this.switcher.sxw(0);
                    return;
                }

                boolean isPlaying = this.transport.fzX();
                double playheadBeats = getDouble(this.transport.rnQ(), 0.0);
                double playStartBeats = getDouble(this.transport.WCx(), playheadBeats);
                double activeCursorBeats = isPlaying ? playheadBeats : playStartBeats;
                boolean switchBars = isSwitchBarsRow();

                // 1. Active Time Selection (anywhere, Stop or Play)
                if (isShowTimeSelection()) {
                    LTT timeSel = findActiveTimeSelection();
                    if (timeSel != null) {
                        double start = timeSel.Nr();
                        double end = timeSel.Dmn();
                        double durBeats = end - start;
                        double durSec = safeBeatsToSeconds(end) - safeBeatsToSeconds(start);
                        String timeText = formatSeconds(durSec);
                        String barsText = switchBars
                                ? formatRelBars(durBeats)
                                : formatAbsBars(activeCursorBeats);
                        showCustom(barsText, timeText, ICON_TIME_SEL, switchBars);
                        return;
                    }
                }

                // 2. Active Loop Region (Play or Stop)
                boolean loopEnabled = isLoopEnabled();
                if (loopEnabled && isShowLoopTime()) {
                    double loopStart = getLoopStart();
                    double loopDuration = getLoopDuration();

                    if (isPlaying) {
                        double relBeats = playheadBeats - loopStart;
                        if (relBeats < 0.0 && !isNegativeBeforeLoop()) {
                            this.switcher.sxw(0);
                            return;
                        }
                        double sec = safeBeatsToSeconds(playheadBeats) - safeBeatsToSeconds(loopStart);
                        String timeText = formatSeconds(sec);
                        String barsText = switchBars
                                ? formatLoopPlayBars(relBeats)
                                : formatAbsBars(playheadBeats);
                        showCustom(barsText, timeText, ICON_LOOP, switchBars);
                        return;
                    } else {
                        boolean atLoopStart = Math.abs(activeCursorBeats - loopStart) < 1e-6;
                        if ((this.loopShowingDuration || atLoopStart) && loopDuration > 1e-9) {
                            double loopEnd = loopStart + loopDuration;
                            double durSec = safeBeatsToSeconds(loopEnd) - safeBeatsToSeconds(loopStart);
                            String timeText = formatSeconds(durSec);
                            String barsText = switchBars
                                    ? formatRelBars(loopDuration)
                                    : formatAbsBars(activeCursorBeats);
                            showCustom(barsText, timeText, ICON_LOOP, switchBars);
                            return;
                        } else {
                            double relBeats = activeCursorBeats - loopStart;
                            if (relBeats < 0.0 && !isNegativeBeforeLoop()) {
                                this.switcher.sxw(0);
                                return;
                            }
                            double sec = safeBeatsToSeconds(activeCursorBeats) - safeBeatsToSeconds(loopStart);
                            String timeText = formatSeconds(sec);
                            String barsText = switchBars
                                    ? formatLoopPlayBars(relBeats)
                                    : formatAbsBars(activeCursorBeats);
                            showCustom(barsText, timeText, ICON_LOOP, switchBars);
                            return;
                        }
                    }
                }

                // 3. Default -> stock transport display
                this.switcher.sxw(0);
            } catch (Throwable t) {
                this.switcher.sxw(0);
                MOD.log("Error computing transport display", t);
            }
        }

        private void showCustom(String topText, String bottomText, int iconIndex, boolean topIsCustom) {
            boolean useOrange = isOrangeAccentText();
            this.topLabel.oUy((useOrange && topIsCustom) ? this.accentOrange : this.digitColor);
            this.bottomLabel.oUy(useOrange ? this.accentOrange : this.digitColor);
            this.topLabel.beK(padSeparators(topText));
            this.bottomLabel.beK(padSeparators(bottomText));
            this.iconSwitcher.sxw(iconIndex);
            this.switcher.sxw(1);
            // Force immediate layout & repaint so the first selection displays cleanly
            this.topLabel.bd();
            this.bottomLabel.bd();
            this.switcher.bd();
            this.switcher.mIp();
        }

        /** Wraps '.' / ':' / ',' with thin spaces (\u2006) to match Bitwig's stock transport typography. */
        private static String padSeparators(String s) {
            StringBuilder sb = new StringBuilder(s.length() * 2);
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '.' || c == ':' || c == ',') {
                    sb.append('\u2006').append(c).append('\u2006');
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private boolean isLoopEnabled() {
            TBa loop = this.transport.HS2();
            return loop != null && Boolean.TRUE.equals(loop.BEU().getValue());
        }

        private double getLoopStart() {
            TBa loop = this.transport.HS2();
            if (loop == null || loop.z31() == null) {
                return 0.0;
            }
            return getDouble(loop.z31().cGX(), 0.0);
        }

        private double getLoopDuration() {
            TBa loop = this.transport.HS2();
            if (loop == null || loop.z31() == null) {
                return 0.0;
            }
            return getDouble(loop.z31().WCx(), 0.0);
        }

        private static double getDouble(lUw obs, double fallback) {
            if (obs == null) {
                return fallback;
            }
            Object v = obs.getValue();
            return v instanceof Number n ? n.doubleValue() : fallback;
        }

        /** Uses Bitwig's own tempo-map converter (Ihy.FUU = beatsToSeconds). */
        private double safeBeatsToSeconds(double beats) {
            double clamped = Math.max(0.0, beats);
            double sec = this.transport.FUU(clamped);
            return Double.isFinite(sec) ? sec : 0.0;
        }

        private String formatAbsBars(double beats) {
            try {
                fp timeSig = this.doc.stE().upb().PL();
                bgn fmt = new bgn(rq3.cyM, 2, false, timeSig);
                return fmt.sxw(Math.max(0.0, beats));
            } catch (Throwable t) {
                return String.format("%.2f", beats);
            }
        }

        private String formatRelBars(double beats) {
            try {
                fp timeSig = this.doc.stE().upb().PL();
                bgn fmt = new bgn(rq3.cyM, 2, true, timeSig);
                return fmt.sxw(Math.max(0.0, beats));
            } catch (Throwable t) {
                return String.format("%.2f", beats);
            }
        }

        private String formatLoopPlayBars(double relBeats) {
            if (relBeats < -1e-9) {
                return "-" + formatRelBars(-relBeats);
            }
            return formatAbsBars(relBeats);
        }

        private static String formatSeconds(double seconds) {
            boolean negative = seconds < -0.0005;
            long totalMs = Math.round(Math.abs(seconds) * 1000.0);
            long ms = totalMs % 1000L;
            long totalSec = totalMs / 1000L;
            long sec = totalSec % 60L;
            long min = totalSec / 60L;
            return (negative ? "-" : "") + String.format("%d:%02d.%03d", min, sec, ms);
        }
    }

    private record Subscription(lUw observable, BVh listener) {
    }
}
