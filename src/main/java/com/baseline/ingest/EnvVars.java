package com.baseline.ingest;

final class EnvVars {
    private EnvVars() {}

    static String get(String primary, String... aliases) {
        String value = read(primary);
        if (isSet(value)) return value;
        if (aliases != null) {
            for (String alias : aliases) {
                value = read(alias);
                if (isSet(value)) return value;
            }
        }
        return null;
    }

    private static String read(String key) {
        if (key == null || key.isBlank()) return null;
        String env = System.getenv(key);
        if (isSet(env)) return env.trim();
        String prop = System.getProperty(key);
        return isSet(prop) ? prop.trim() : null;
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }
}
