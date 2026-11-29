package fr.xephi.authme.data.auth;

/** Client identity recorded for registration quotas, independent of online status. */
public enum ClientType {
    UNKNOWN,
    JAVA,
    BEDROCK;

    public static ClientType fromDatabase(String value) {
        for (ClientType type : values()) {
            if (type.name().equals(value)) {
                return type;
            }
        }
        return UNKNOWN;
    }
}
