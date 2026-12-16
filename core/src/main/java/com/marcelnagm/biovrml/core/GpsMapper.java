package com.marcelnagm.biovrml.core;

/**
 * Converte fixes de GPS (latitude/longitude) em deslocamento em metros (leste, norte) em relação a um ponto-base,
 * com filtro de suavização e descarte de fixes imprecisos. Não depende de Android.
 *
 * Uso: {@link #update} a cada fix; {@link #rebase} quando o usuário foi levado a outro lugar por outro meio
 * (teleporte, botão de estação); {@link #east()} / {@link #north()} dão o deslocamento desde o ponto-base.
 */
public final class GpsMapper {
    /** Fixes com precisão pior que isto (m) são ignorados. */
    public static final double MAX_ACCURACY_M = 20.0;
    private static final double M_PER_DEG = 111320.0;

    private boolean hasOrigin;
    private double originLat, originLon, cosLat = 1;
    private double e, n;          // posição filtrada, em m desde a origem fixa
    private double baseE, baseN;  // ponto-base (rebase)
    private double accuracy = Double.NaN;
    private int accepted;

    /** @return true se o fix foi aceito. */
    public boolean update(double lat, double lon, double accuracyM) {
        if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat) > 90 || Math.abs(lon) > 180) {
            return false;
        }
        if (!(accuracyM > 0) || accuracyM > MAX_ACCURACY_M) {
            return false;
        }
        if (!hasOrigin) {
            hasOrigin = true;
            originLat = lat;
            originLon = lon;
            cosLat = Math.cos(Math.toRadians(lat));
            e = 0;
            n = 0;
            baseE = 0;
            baseN = 0;
        } else {
            double fe = (lon - originLon) * cosLat * M_PER_DEG;
            double fn = (lat - originLat) * M_PER_DEG;
            double alpha = accuracyM <= 5 ? 0.5 : 0.25;   // fix pior pesa menos
            e += alpha * (fe - e);
            n += alpha * (fn - n);
        }
        accuracy = accuracyM;
        accepted++;
        return true;
    }

    public boolean hasFix() {
        return hasOrigin;
    }

    public int acceptedFixes() {
        return accepted;
    }

    /** Última precisão aceita, em metros (NaN se nenhuma). */
    public double accuracy() {
        return accuracy;
    }

    /** Passa a medir o deslocamento a partir da posição atual. */
    public void rebase() {
        baseE = e;
        baseN = n;
    }

    public double east() {
        return e - baseE;
    }

    public double north() {
        return n - baseN;
    }
}
