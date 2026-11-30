package com.logisim.android;

import android.content.Context;
import android.content.SharedPreferences;

final class Prefs {
    private Prefs() {}
    static SharedPreferences get(Context c) { return c.getSharedPreferences("logisim", Context.MODE_PRIVATE); }
    static final String DIR = "dir_uri";   // chosen resource folder (SAF tree URI)
    static final String JAR = "jar_name";  // optional file name; blank = auto-detect
    static final String CIRC = "circ_name"; // optional circuit to open on start
}
