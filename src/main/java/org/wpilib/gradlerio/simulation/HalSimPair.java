package org.wpilib.gradlerio.simulation;

import java.io.Serializable;

public class HalSimPair implements Serializable {
    private static final long serialVersionUID = 1L;

    public final String name;
    public final String libName;
    public final boolean defaultEnabled;

    public HalSimPair(String name, String libName, boolean defaultEnabled) {
        this.name = name;
        this.libName = libName;
        this.defaultEnabled = defaultEnabled;
    }

    public HalSimPair withDefaultEnabled(boolean defaultEnabled) {
        return new HalSimPair(this.name, this.libName, defaultEnabled);
    }
}
