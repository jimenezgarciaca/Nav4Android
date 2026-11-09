package com.eddyizm.tempus.subsonic;

import com.eddyizm.tempus.subsonic.utils.StringUtil;

import java.util.UUID;

public class SubsonicPreferences {
    private String serverUrl;
    private String username;
    private final String clientName = "Nav4Android";
    private SubsonicAuthentication authentication;

    public String getServerUrl() {
        return serverUrl;
    }

    public String getUsername() {
        return username;
    }

    public String getClientName() {
        return clientName;
    }

    public SubsonicAuthentication getAuthentication() {
        return authentication;
    }

    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    // En baja seguridad se manda la contraseña aunque quede un token guardado; si no, el token
    // guardado (se borra en cada inicio de sesión, así que es de esta contraseña) o uno nuevo.
    public void setAuthentication(String password, String token, String salt, boolean isLowSecurity) {
        if (password != null && isLowSecurity) {
            this.authentication = new SubsonicAuthentication(password, true);
        } else if (token != null && salt != null) {
            this.authentication = new SubsonicAuthentication(token, salt);
        } else if (password != null) {
            this.authentication = new SubsonicAuthentication(password, false);
        }
    }

    public static class SubsonicAuthentication {
        private String password;
        private String salt;
        private String token;

        public SubsonicAuthentication(String password, boolean isLowSecurity) {
            if (isLowSecurity) {
                this.password = password;
            } else {
                update(password);
            }
        }

        public SubsonicAuthentication(String token, String salt) {
            this.token = token;
            this.salt = salt;
        }

        public String getPassword() {
            return password;
        }

        public String getSalt() {
            return salt;
        }

        public String getToken() {
            return token;
        }

        void update(String password) {
            this.salt = UUID.randomUUID().toString();
            this.token = StringUtil.tokenize(password + salt);
        }
    }
}
