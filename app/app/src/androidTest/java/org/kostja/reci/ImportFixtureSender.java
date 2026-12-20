package org.kostja.reci;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

public class ImportFixtureSender extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String pkg = getPackageName();
        Intent share = new Intent(Intent.ACTION_VIEW);
        share.setDataAndType(Uri.parse("content://" + pkg + ".export/download"), "text/tab-separated-values");
        share.setComponent(new ComponentName(pkg.substring(0, pkg.length() - ".test".length()), "org.kostja.reci.ui.ImportDeck"));
        if (getIntent().getBooleanExtra("grant", false)) share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(share);
        finish();
    }
}
