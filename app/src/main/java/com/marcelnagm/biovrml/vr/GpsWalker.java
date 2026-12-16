package com.marcelnagm.biovrml.vr;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import com.marcelnagm.biovrml.core.GpsMapper;

/**
 * Acompanha o deslocamento real do usuário pelo GPS (e pelo provedor de rede como reserva) e o entrega como
 * deslocamento (leste, norte) em metros desde o último {@link #rebase()}.
 */
final class GpsWalker implements LocationListener {
    private final LocationManager manager;
    private final GpsMapper mapper = new GpsMapper();
    private final Object lock = new Object();
    private boolean running;
    private volatile boolean enabled = true;

    GpsWalker(Context context) {
        manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    /** Exige a permissão ACCESS_FINE_LOCATION já concedida. */
    @SuppressWarnings("MissingPermission")
    boolean start() {
        if (manager == null || running) {
            return running;
        }
        try {
            boolean any = false;
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0f, this, Looper.getMainLooper());
                any = true;
            }
            running = any;
        } catch (SecurityException e) {
            running = false;
        }
        return running;
    }

    void stop() {
        if (manager != null && running) {
            manager.removeUpdates(this);
        }
        running = false;
    }

    boolean isRunning() {
        return running;
    }

    boolean isEnabled() {
        return enabled;
    }

    boolean toggleEnabled() {
        enabled = !enabled;
        if (enabled) {
            rebase();
        }
        return enabled;
    }

    boolean hasFix() {
        synchronized (lock) {
            return mapper.hasFix();
        }
    }

    /** Precisão do último fix aceito (m), NaN se não houver. */
    double accuracy() {
        synchronized (lock) {
            return mapper.accuracy();
        }
    }

    void rebase() {
        synchronized (lock) {
            mapper.rebase();
        }
    }

    /** out = {leste, norte} em metros desde o último rebase. */
    void offset(double[] out) {
        synchronized (lock) {
            out[0] = mapper.east();
            out[1] = mapper.north();
        }
    }

    @Override
    public void onLocationChanged(Location l) {
        double acc = l.hasAccuracy() ? l.getAccuracy() : Double.NaN;
        synchronized (lock) {
            mapper.update(l.getLatitude(), l.getLongitude(), acc);
        }
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    @Override
    public void onProviderEnabled(String provider) {
    }

    @Override
    public void onProviderDisabled(String provider) {
    }
}
