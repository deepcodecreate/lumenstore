package com.opensourcefinder.app.security;

public final class SecurityFinding {
    public static final int OK = 0;
    public static final int INFO = 1;
    public static final int WARN = 2;
    public static final int DANGER = 3;

    public final int level;
    public final int titleRes;
    public final int descRes;
    public final String settingsAction;
    public final Object[] args;

    public SecurityFinding(int level, int titleRes, int descRes, String settingsAction, Object... args) {
        this.level = level;
        this.titleRes = titleRes;
        this.descRes = descRes;
        this.settingsAction = settingsAction;
        this.args = args == null ? new Object[0] : args;
    }
}
