package de.mein.equalizer;

import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.util.Log;

/** Der Klangeffekt auf einer Audio-Sitzung. Sitzung 0 ist alles, was das Handy abspielt. */
final class Fx {
    private DynamicsProcessing fine;
    private Equalizer simple;   // Ersatz mit den Baendern des Geraets, wenn der genaue Effekt fehlt

    Fx(int session) {
        try {
            DynamicsProcessing.Config config = new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, Eq.FINE, false, 0, false, 0, true).build();
            fine = new DynamicsProcessing(1000, session, config);
        } catch (RuntimeException e) {
            Log.w("Equalizer", "DynamicsProcessing fehlt, nehme Equalizer", e);
            simple = new Equalizer(1000, session);   // wirft weiter, wenn auch das nicht geht
        }
    }

    void apply(double[] g, double pre, double balance, boolean limit, boolean on) {
        try {
            if (fine != null) {
                DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, Eq.FINE);
                for (int i = 0; i < Eq.FINE; i++) eq.setBand(i, new DynamicsProcessing.EqBand(true, Eq.cutoff(i), Eq.fine(g, i)));
                fine.setPreEqAllChannelsTo(eq);
                fine.setInputGainbyChannel(0, (float) (pre + Eq.side(balance, true)));
                fine.setInputGainbyChannel(1, (float) (pre + Eq.side(balance, false)));
                fine.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, limit, 0, 1f, 60f, 10f, -1f, 0f));
                fine.setEnabled(on);
            } else {
                short[] range = simple.getBandLevelRange();
                for (short b = 0; b < simple.getNumberOfBands(); b++) {
                    double db = Eq.at(g, simple.getCenterFreq(b) / 1000.0) + pre;
                    simple.setBandLevel(b, (short) Math.max(range[0], Math.min(range[1], Math.round(db * 100))));
                }
                simple.setEnabled(on);
            }
        } catch (RuntimeException e) { Log.w("Equalizer", "Effekt nicht gesetzt", e); }
    }

    void release() {
        try { if (fine != null) fine.release(); if (simple != null) simple.release(); } catch (RuntimeException e) { Log.w("Equalizer", e); }
    }
}
