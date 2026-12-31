package dev.e7g.padflow;

/** Shared by the standalone picker and Shell; must not link Xposed in the picker. */
final class HostProfile {
    private HostProfile() {}

    static boolean chiron(int sdk,String device) {
        return sdk==35 && "chiron".equals(device);
    }

    static boolean supported(int sdk,String device) {
        return sdk==37 || chiron(sdk,device);
    }

    static boolean phone() {
        return chiron(android.os.Build.VERSION.SDK_INT,android.os.Build.DEVICE);
    }

    static boolean retiredPicker(boolean sameOwner,boolean samePicker,boolean focused,
                                 boolean visible,boolean requested) {
        return sameOwner && samePicker && !focused && !visible && !requested;
    }

    // A tall landscape keyboard on chiron leaves 174 px above the IME.
    // Do not stack the search field on top of the only remaining row.
    static boolean beside(boolean side,int width,int height,int ime,int top,int row) {
        return !side && row>0 && ime>0 && top>=0 && width>height && height>0 &&
                width/row>=6 && (long)height-ime-top<3L*row;
    }
}
