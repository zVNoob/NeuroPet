package com.group_finity.mascot.platform;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.environment.Environment;
import com.group_finity.mascot.platform.generic.GenericNativeFactory;
import com.group_finity.mascot.platform.mac.MacNativeFactory;
import com.group_finity.mascot.platform.virtual.VirtualNativeFactory;
import com.group_finity.mascot.platform.win.WindowsNativeFactory;
import com.sun.jna.Platform;

/**
 * Provides utilities for accessing the native environment and creating translucent windows that are
 * optimized for the current environment.
 * On Linux, selects {@link GenericNativeFactory} for ARGB/XShape and multi-monitor work-area support.
 */
public abstract class NativeFactory {
    private static NativeFactory instance;

    static {
        resetInstance();
    }

    public static NativeFactory getInstance() {
        return instance;
    }

    public static void resetInstance() {
        boolean windowedMode = Main.getInstance().getSettings().windowedMode;

        if (windowedMode) {
            instance = new VirtualNativeFactory();
        } else if (Platform.isWindows()) {
            instance = new WindowsNativeFactory();
        } else if (Platform.isMac()) {
            instance = new MacNativeFactory();
        } else {
            instance = new GenericNativeFactory();
        }
    }

    public abstract Environment getEnvironment();

    public abstract TranslucentWindow newTranslucentWindow();
}
