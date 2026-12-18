package io.github.jimenezgarciaca.nav4android.subsonic.utils;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

public class StringUtil {
    // Parámetros de la API de Subsonic que identifican o autentican al usuario.
    private static final Set<String> CREDENTIAL_PARAMS = new HashSet<>(Arrays.asList("u", "p", "t", "s"));
    private static final Pattern CREDENTIAL_PATTERN = Pattern.compile("([?&](?:u|p|t|s)=)[^&#\\s]*");

    public static String tokenize(String s) {
        final String MD5 = "MD5";
        try {
            MessageDigest digest = java.security.MessageDigest.getInstance(MD5);
            digest.update(s.getBytes());
            byte[] messageDigest = digest.digest();

            StringBuilder hexString = new StringBuilder();
            for (byte aMessageDigest : messageDigest) {
                StringBuilder h = new StringBuilder(Integer.toHexString(0xFF & aMessageDigest));
                while (h.length() < 2) {
                    h.insert(0, "0");
                }
                hexString.append(h);
            }
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            e.printStackTrace();
        }
        return "";
    }

    /** Texto apto para el registro: tacha los valores de u, p, t y s de las direcciones que contenga. */
    public static String redactCredentials(CharSequence text) {
        if (text == null) return null;
        return CREDENTIAL_PATTERN.matcher(text).replaceAll("$1***");
    }

    /**
     * La dirección sin u, p, t ni s. El token y la sal cambian en cada inicio de sesión, así que una
     * clave de caché que los incluya deja de servir al volver a entrar.
     */
    public static String withoutCredentials(String url) {
        if (url == null) return null;
        int query = url.indexOf('?');
        if (query < 0) return url;
        int fragment = url.indexOf('#', query);
        String params = fragment < 0 ? url.substring(query + 1) : url.substring(query + 1, fragment);

        StringBuilder kept = new StringBuilder();
        for (String param : params.split("&")) {
            if (param.isEmpty()) continue;
            int equals = param.indexOf('=');
            String name = equals < 0 ? param : param.substring(0, equals);
            if (CREDENTIAL_PARAMS.contains(name)) continue;
            if (kept.length() > 0) kept.append('&');
            kept.append(param);
        }

        StringBuilder result = new StringBuilder(url.substring(0, query));
        if (kept.length() > 0) result.append('?').append(kept);
        if (fragment >= 0) result.append(url.substring(fragment));
        return result.toString();
    }
}
