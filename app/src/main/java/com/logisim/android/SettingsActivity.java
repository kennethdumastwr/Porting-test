package com.logisim.android;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;

public class SettingsActivity extends Activity {
    private static final int PICK_DIR = 1;
    private TextView dirView;
    private EditText jarEdit, circEdit;
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = Prefs.get(this);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, p, p, p);

        TextView title = new TextView(this);
        title.setText("Logisim – resource folder");
        title.setTextSize(22);
        root.addView(title);

        dirView = new TextView(this);
        dirView.setPadding(0, p, 0, p);
        root.addView(dirView);

        Button pick = new Button(this);
        pick.setText("Choose folder…");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, PICK_DIR);
        });
        root.addView(pick);

        jarEdit = field(root, "Jar/exe/zip file name (blank = first .jar, else .exe/.zip in folder)", Prefs.JAR);
        circEdit = field(root, "Circuit (.circ) to open on start (optional)", Prefs.CIRC);

        Button run = new Button(this);
        run.setText("Save & run");
        run.setOnClickListener(v -> {
            prefs.edit().putString(Prefs.JAR, jarEdit.getText().toString().trim())
                    .putString(Prefs.CIRC, circEdit.getText().toString().trim()).apply();
            if (prefs.getString(Prefs.DIR, null) == null) {
                Toast.makeText(this, "Choose a folder first", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra("reload", true);
            startActivity(i);
            finish();
        });
        root.addView(run);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
        refresh();
    }

    private EditText field(LinearLayout root, String hint, String key) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setText(prefs.getString(key, ""));
        root.addView(e);
        return e;
    }

    private void refresh() {
        String d = prefs.getString(Prefs.DIR, null);
        dirView.setText(d == null ? "No folder selected" : "Folder: " + Uri.decode(d));
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK_DIR && res == RESULT_OK && data != null && data.getData() != null) {
            Uri u = data.getData();
            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            prefs.edit().putString(Prefs.DIR, u.toString()).apply();
            refresh();
        }
    }
}
