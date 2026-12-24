package de.mein.equalizer;

/** Reine Klangrechnung, ohne Android. */
final class Eq {
    static final String[] NAMES = {"Neutral", "Bass Boost", "Rock", "Pop", "Hip-Hop", "Techno", "Klassik", "Stimme", "Höhen", "Leise hören", "Kleine Boxen"};
    static final double[][] GAINS = {
        {0, 0, 0, 0, 0, 0, 0, 0, 0, 0}, {7, 6, 4.5, 2, 0, 0, 0, 0, 0, 0}, {4.5, 3.5, 2, -0.5, -1.5, -0.5, 1.5, 3, 4, 4},
        {-1, 0, 1.5, 3, 3.5, 2.5, 1, 0, 0.5, 1}, {6, 5, 2.5, 1.5, -1, -0.5, 1, 0.5, 2, 2.5}, {5.5, 4.5, 1, -1.5, -2, 0, 1.5, 3, 4, 3.5},
        {2.5, 2, 1, 0, 0, 0, -0.5, 0.5, 2, 3}, {-6, -4, -2, 0.5, 3, 4, 4, 2.5, 0, -2}, {0, 0, 0, 0, 0, 1, 2.5, 4.5, 6, 6.5},
        {6, 4.5, 2.5, 0.5, -0.5, 0, 0.5, 2, 4, 5}, {-8, -2, 4, 3.5, 1.5, 0, 1, 2, 2.5, 1.5}};
    /** 28 Baender im Terzabstand von 31 Hz bis 16 kHz: feiner als die 10 Regler, damit keine Stufen entstehen. */
    static final int FINE = 28;

    static float cutoff(int i) { return i == FINE - 1 ? 20000 : (float) (31.25 * Math.pow(2, (i + 0.5) / 3)); }
    static float fine(double[] g, int i) { return (float) at(g, 31.25 * Math.pow(2, i / 3.0)); }

    /** Verstaerkung bei einer Frequenz, zwischen den Reglern linear verbunden. */
    static double at(double[] g, double hz) {
        double x = Math.max(0, Math.min(9, Math.log(hz / 31.25) / Math.log(2)));
        int i = Math.min(8, (int) x);
        return g[i] + (g[i + 1] - g[i]) * (x - i);
    }

    static double headroom(double[] g) {
        double m = 0;
        for (double v : g) m = Math.max(m, v);
        return -m;
    }

    /** Daempfung einer Seite in dB. balance: -100 (links) bis 100 (rechts). */
    static double side(double balance, boolean left) {
        double cut = Math.max(0, left ? balance : -balance) / 100;
        return cut >= 0.999 ? -60 : 20 * Math.log10(1 - cut);
    }

    static boolean same(double[] a, double[] b) {
        for (int i = 0; i < 10; i++) if (Math.abs(a[i] - b[i]) > 0.01) return false;
        return true;
    }
}
