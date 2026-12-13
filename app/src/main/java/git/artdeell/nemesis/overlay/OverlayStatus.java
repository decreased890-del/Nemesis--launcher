package git.artdeell.nemesis.overlay;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * What the in-game overlay actually did last time, kept where the launcher can read it without
 * a game running: the game writes it in its own process, the launcher shows it on the home
 * screen. Every step of the way is recorded, so a session that never got as far as the overlay
 * still says how far it did get — the difference between "the button is not drawn" and "the
 * overlay was never asked for", which no amount of guessing could tell apart.
 */
public final class OverlayStatus {
    public static final String FILE = "overlay-status.txt";

    private OverlayStatus() {}

    public static void record(Context context, String outcome) {
        try {
            File file = new File(context.getFilesDir(), FILE);
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write((System.currentTimeMillis() + " " + outcome)
                        .getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
            // A diagnostic that cannot be written must not break the overlay.
        }
    }

    /** The last outcome without its timestamp, or null when no game session has recorded one. */
    public static String last(Context context) {
        try {
            File file = new File(context.getFilesDir(), FILE);
            if (!file.isFile()) return null;
            String text = org.apache.commons.io.FileUtils
                    .readFileToString(file, StandardCharsets.UTF_8).trim();
            int space = text.indexOf(' ');
            return space > 0 ? text.substring(space + 1) : text;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The trace's file: the menu's and the game's lifecycle, newest line last. */
    public static final String TRACE = "overlay-trace.txt";
    /** Enough for a session or two; the file is read whole into a dialog. */
    private static final int TRACE_LINES = 200;

    /**
     * One line of what the game and its menu did, in order: which screen opened, which paused,
     * which resumed, and — the reason this exists — who asked the game to start again. A restart
     * is only ever asked for by name, so the name and the caller are what a report needs.
     */
    public static void trace(android.content.Context context, String line) {
        try {
            File file = new File(context.getFilesDir(), TRACE);
            java.util.List<String> lines = new java.util.ArrayList<>();
            if (file.isFile()) {
                String text = org.apache.commons.io.FileUtils
                        .readFileToString(file, StandardCharsets.UTF_8);
                for (String kept : text.split("\n")) {
                    if (!kept.trim().isEmpty()) lines.add(kept);
                }
            }
            lines.add(new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
                    .format(new java.util.Date()) + " " + line);
            while (lines.size() > TRACE_LINES) lines.remove(0);
            try (FileOutputStream out = new FileOutputStream(file)) {
                for (String kept : lines) {
                    out.write((kept + "\n").getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Throwable ignored) {
            // A diagnostic that cannot be written must not break the game.
        }
    }

    /** The whole trace, or null when nothing was recorded. */
    public static String traceText(android.content.Context context) {
        try {
            File file = new File(context.getFilesDir(), TRACE);
            if (!file.isFile()) return null;
            return org.apache.commons.io.FileUtils
                    .readFileToString(file, StandardCharsets.UTF_8).trim();
        } catch (Throwable t) {
            return null;
        }
    }
}
