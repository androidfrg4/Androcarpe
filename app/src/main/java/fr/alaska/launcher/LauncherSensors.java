package fr.alaska.launcher;

import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Couche capteurs : vitesse GPS réelle et météo réelle (Open-Meteo, sans clé d'API).
 * - La permission de localisation est demandée à l'exécution (obligatoire dès Android 6).
 * - La météo utilise la dernière position connue, puis la ville de secours des réglages.
 * - Toutes les mises à jour de l'écran passent par le thread principal.
 */
public abstract class LauncherSensors extends LauncherUi {

    private static final int PERMISSION_REQUEST = 41;

    private LocationManager locationManager;
    private LocationListener gpsListener;
    private LocationListener networkListener;
    private boolean sensorsStarted;

    /** Prévenu à chaque position GPS utile (la carte satellite s'y abonne). */
    protected volatile Runnable onLocationHook;

    /** Dernier point utilisé pour accumuler la distance du trajet. */
    private Location lastTripFix;

    /** Rue courante : anti-doublon et limitation (1 recherche / min ou 300 m parcourus). */
    private volatile boolean geocoding;
    private long lastGeocodeMs;
    private float lastGeocodeLat;
    private float lastGeocodeLon;

    /** Météo en route : nouvelle recherche après 30 min ou 20 km parcourus. */
    private long lastWxMs;
    private float lastWxLat;
    private float lastWxLon;

    @Override
    protected void initSensors() {
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        startSensors();
    }

    @Override
    protected void onResumeSensors() {
        startSensors();
    }

    @Override
    protected void onPauseSensors() {
        stopSensors();
    }

    /** Démarre le GPS et lance une première météo. Ne recrée jamais rien en double. */
    protected void startSensors() {
        if (sensorsStarted) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, PERMISSION_REQUEST);
            // En attendant l'accord : météo depuis la dernière position connue ou la ville.
            refreshWeather();
            return;
        }
        try {
            gpsListener = new SpeedListener();
            networkListener = new SpeedListener();
            if (locationManager.getAllProviders().contains(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener);
            }
            if (locationManager.getAllProviders().contains(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 0f, networkListener);
            }
            sensorsStarted = true;
        } catch (Exception e) {
            logError("Impossible de démarrer le GPS", e);
        }

        // Dernière position connue : météo immédiate si disponible.
        Location last = lastKnownLocation();
        if (last != null) {
            prefs.edit().putFloat("wx_lat", (float) last.getLatitude())
                    .putFloat("wx_lon", (float) last.getLongitude()).apply();
            fetchWeatherAt(last.getLatitude(), last.getLongitude());
        } else {
            refreshWeather();
        }
    }

    /** Arrête le GPS proprement (sans le désactiver pour toujours). */
    protected void stopSensors() {
        if (!sensorsStarted) {
            return;
        }
        try {
            if (gpsListener != null) {
                locationManager.removeUpdates(gpsListener);
            }
            if (networkListener != null) {
                locationManager.removeUpdates(networkListener);
            }
        } catch (SecurityException e) {
            logError("Arrêt du GPS refusé", e);
        }
        sensorsStarted = false;
    }

    private Location lastKnownLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        Location best = null;
        for (String provider : locationManager.getAllProviders()) {
            try {
                Location l = locationManager.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) {
                    best = l;
                }
            } catch (SecurityException | IllegalArgumentException e) {
                logError("Dernière position indisponible pour " + provider, e);
            }
        }
        return best;
    }

    private class SpeedListener implements LocationListener {
        /** État du chronomètre 0–100 : en attente du départ à l'arrêt. */
        private boolean accelArmed = true;
        private boolean accelRunning;
        private long accelStartMs;

        @Override
        public void onLocationChanged(Location location) {
            // Vitesse réelle du GPS en km/h (0 au départ = pas encore mesurée).
            float ms = location.getSpeed();
            final String kmh = String.valueOf(Math.round(ms * 3.6f));
            prefs.edit().putFloat("wx_lat", (float) location.getLatitude())
                    .putFloat("wx_lon", (float) location.getLongitude()).apply();
            updateTrip(location, ms * 3.6f);
            maybeGeocodeStreet(location);
            maybeRefreshWeather(location);
            main.post(new Runnable() {
                @Override
                public void run() {
                    showSpeed(kmh);
                    Runnable hook = onLocationHook;
                    if (hook != null) {
                        hook.run();
                    }
                }
            });
        }

        /**
         * Ordinateur de bord (technique des traceurs GPS open-source) :
         * distance accumulée entre fixes, temps de trajet, vitesses moy/max,
         * cap cardinal, altitude, et chronomètre 0–100 km/h avec record.
         */
        private void updateTrip(Location loc, float kmh) {
            float accuracy = loc.getAccuracy();
            long now = android.os.SystemClock.elapsedRealtime();

            if (accuracy <= 30f && lastTripFix != null) {
                long dtMs = loc.getTime() - lastTripFix.getTime();
                if (dtMs > 0L && dtMs < 10000L && kmh > 2f) {
                    float step = lastTripFix.distanceTo(loc);
                    prefs.edit()
                            .putFloat("trip_m", prefs.getFloat("trip_m", 0f) + step)
                            .putLong("trip_ms", prefs.getLong("trip_ms", 0L) + dtMs)
                            .putFloat("trip_max", Math.max(prefs.getFloat("trip_max", 0f), kmh))
                            .apply();
                }
            }
            if (accuracy <= 30f) {
                lastTripFix = new Location(loc);
            }

            // Position pour la carte trajet : altitude et cap cardinal.
            prefs.edit()
                    .putFloat("trip_alt", (float) loc.getAltitude())
                    .putFloat("trip_bearing", loc.hasBearing() ? loc.getBearing() : -1f)
                    .apply();

            // Chronomètre 0–100 : arme à l'arrêt, départ dès 3 km/h, arrêt à 100.
            if (accelRunning) {
                if (kmh >= 100f) {
                    accelRunning = false;
                    float seconds = (now - accelStartMs) / 1000f;
                    prefs.edit()
                            .putFloat("accel_last", seconds)
                            .putFloat("accel_best", bestAccel(seconds))
                            .apply();
                } else if (now - accelStartMs > 60000L) {
                    accelRunning = false;
                }
            } else if (accelArmed && kmh > 3f) {
                accelRunning = true;
                accelArmed = false;
                accelStartMs = now;
            }
            if (!accelRunning && kmh < 2f) {
                accelArmed = true;
            }
        }

        private float bestAccel(float seconds) {
            float best = prefs.getFloat("accel_best", Float.MAX_VALUE);
            return seconds < best ? seconds : best;
        }

        /** Météo en route (litedash) : rafraîchit après 30 min ou 20 km parcourus. */
        private void maybeRefreshWeather(Location loc) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (lastWxMs != 0L && now - lastWxMs < 1800000L) {
                return;
            }
            float movedKm = lastWxMs == 0L ? Float.MAX_VALUE : distanceKm(
                    lastWxLat, lastWxLon, (float) loc.getLatitude(), (float) loc.getLongitude());
            if (lastWxMs != 0L && movedKm < 20f) {
                return;
            }
            lastWxMs = now;
            lastWxLat = (float) loc.getLatitude();
            lastWxLon = (float) loc.getLongitude();
            fetchWeatherAt(loc.getLatitude(), loc.getLongitude());
        }

        /** Distance approximative en km entre deux points (formule haversine légère). */
        private static float distanceKm(float lat1, float lon1, float lat2, float lon2) {
            double dLat = Math.toRadians(lat2 - lat1);
            double dLon = Math.toRadians(lon2 - lon1);
            double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                    + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                    * Math.sin(dLon / 2) * Math.sin(dLon / 2);
            return (float) (6371.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)));
        }

        /**
         * « Vous roulez sur… » (technique de Kesh Car) : Geocoder système,
         * thread séparé, au plus une recherche par minute ou 300 m parcourus.
         */
        private void maybeGeocodeStreet(final Location loc) {
            if (geocoding) {
                return;
            }
            long now = android.os.SystemClock.elapsedRealtime();
            float moved = lastGeocodeMs == 0L ? Float.MAX_VALUE : (float) Math.hypot(
                    (loc.getLatitude() - lastGeocodeLat) * 111320.0,
                    (loc.getLongitude() - lastGeocodeLon) * 111320.0
                            * Math.cos(Math.toRadians(loc.getLatitude())));
            if (now - lastGeocodeMs < 60000L && moved < 300f) {
                return;
            }
            geocoding = true;
            lastGeocodeMs = now;
            lastGeocodeLat = (float) loc.getLatitude();
            lastGeocodeLon = (float) loc.getLongitude();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String label = "";
                    try {
                        java.util.List<android.location.Address> list = new android.location.Geocoder(
                                LauncherSensors.this, java.util.Locale.getDefault())
                                .getFromLocation(loc.getLatitude(), loc.getLongitude(), 1);
                        if (list != null && !list.isEmpty()) {
                            android.location.Address a = list.get(0);
                            String street = a.getThoroughfare();
                            String city = a.getLocality() != null ? a.getLocality()
                                    : (a.getSubAdminArea() != null ? a.getSubAdminArea()
                                    : a.getAdminArea());
                            if (street != null && city != null) {
                                label = street + ", " + city;
                            } else {
                                label = street != null ? street
                                        : (city != null ? city : "");
                            }
                        }
                    } catch (Exception e) {
                        // Sans backend de géocodage : on garde l'ancienne valeur.
                    }
                    final String result = label;
                    if (!result.isEmpty()) {
                        prefs.edit().putString("street_label", result).apply();
                    }
                    geocoding = false;
                }
            }, "geocode").start();
        }

        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
            log("GPS activé : " + provider);
        }

        @Override
        public void onProviderDisabled(String provider) {
            log("GPS désactivé : " + provider);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST) {
            boolean granted = false;
            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_GRANTED) {
                    granted = true;
                }
            }
            if (granted) {
                stopSensors();
                startSensors();
            } else {
                log("Permission de localisation refusée : vitesse et météo locale indisponibles");
            }
        }
    }

    /**
     * Met à jour la météo.
     * Priorité : position GPS récente sauvegardée, sinon ville choisie dans les réglages.
     */
    protected void refreshWeather() {
        if (prefs.contains("wx_lat") && prefs.contains("wx_lon")) {
            fetchWeatherAt(prefs.getFloat("wx_lat", 0f), prefs.getFloat("wx_lon", 0f));
            return;
        }
        String city = prefs.getString("wx_city", ClientConfig.METEO_VILLE_PAR_DEFAUT);
        if (city == null || city.trim().isEmpty()) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    showWeather(getString(R.string.dash), "");
                }
            });
            return;
        }
        fetchCityWeather(city.trim());
    }

    /** Météo par ville : géocodage puis prévisions, le tout hors du thread principal. */
    private void fetchCityWeather(final String city) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=fr&name="
                            + java.net.URLEncoder.encode(city, "UTF-8");
                    JSONObject geo = new JSONObject(httpGet(url));
                    org.json.JSONArray results = geo.optJSONArray("results");
                    if (results == null || results.length() == 0) {
                        postWeather(getString(R.string.dash), "Ville inconnue");
                        return;
                    }
                    JSONObject place = results.getJSONObject(0);
                    fetchWeatherAt(place.getDouble("latitude"), place.getDouble("longitude"));
                } catch (Exception e) {
                    logError("Géocodage météo impossible", e);
                    postWeather(getString(R.string.dash), "Météo indisponible");
                }
            }
        }).start();
    }

    /** Appelle Open-Meteo et affiche température + description (org.json uniquement). */
    protected void fetchWeatherAt(final double lat, final double lon) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat
                            + "&longitude=" + lon
                            + "&current=temperature_2m,weather_code,wind_speed_10m&timezone=auto"
                            + "&daily=sunrise,sunset&forecast_days=1";
                    JSONObject json = new JSONObject(httpGet(url));
                    JSONObject current = json.getJSONObject("current");
                    double temp = current.getDouble("temperature_2m");
                    int code = current.getInt("weather_code");
                    try {
                        org.json.JSONArray sunrise = json.getJSONObject("daily").getJSONArray("sunrise");
                        org.json.JSONArray sunset = json.getJSONObject("daily").getJSONArray("sunset");
                        String sr = sunrise.getString(0);
                        String ss = sunset.getString(0);
                        prefs.edit()
                                .putString("wx_sunrise", sr.substring(sr.length() - 5))
                                .putString("wx_sunset", ss.substring(ss.length() - 5))
                                .apply();
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                onSunTimesChanged();
                            }
                        });
                    } catch (Exception e) {
                        logError("Horaires soleil indisponibles", e);
                    }
                    postWeather(String.format(java.util.Locale.FRANCE, "%.0f°C", temp),
                            weatherText(code));
                } catch (Exception e) {
                    logError("Météo indisponible", e);
                    postWeather(getString(R.string.dash), "Météo indisponible");
                }
            }
        }).start();
    }

    /** Mise à jour de l'écran : TOUJOURS sur le thread principal. */
    private void postWeather(final String temp, final String description) {
        main.post(new Runnable() {
            @Override
            public void run() {
                showWeather(temp, description);
            }
        });
    }

    private String httpGet(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        try {
            int code = connection.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code + " pour " + address);
            }
            InputStream in = connection.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }
            reader.close();
            return builder.toString();
        } finally {
            connection.disconnect();
        }
    }

    /** Codes météo Open-Meteo traduits en français. */
    private String weatherText(int code) {
        switch (code) {
            case 0: return "Ciel dégagé";
            case 1: case 2: return "Peu nuageux";
            case 3: return "Couvert";
            case 45: case 48: return "Brouillard";
            case 51: case 53: case 55: return "Bruine";
            case 56: case 57: return "Bruine verglaçante";
            case 61: case 63: case 65: return "Pluie";
            case 66: case 67: return "Pluie verglaçante";
            case 71: case 73: case 75: return "Neige";
            case 77: return "Grains de neige";
            case 80: case 81: case 82: return "Averses";
            case 85: case 86: return "Averses de neige";
            case 95: return "Orage";
            case 96: case 99: return "Orage et grêle";
            default: return "";
        }
    }
}
