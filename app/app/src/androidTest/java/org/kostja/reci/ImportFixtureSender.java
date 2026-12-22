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
        boolean archive = getIntent().getBooleanExtra("archive", false);
        Uri uri = Uri.parse("content://" + pkg + ".export/" + (archive ? "modern.apkg" : "download"));
        Intent share = new Intent(getIntent().getBooleanExtra("send", false) ? Intent.ACTION_SEND : Intent.ACTION_VIEW);
        String type = archive ? "application/octet-stream" : "text/tab-separated-values";
        if (Intent.ACTION_SEND.equals(share.getAction())) {
            share.setType(type);
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.setClipData(android.content.ClipData.newRawUri("deck", uri));
        } else share.setDataAndType(uri, type);
        share.setComponent(new ComponentName(pkg.substring(0, pkg.length() - ".test".length()), "org.kostja.reci.ui.ImportDeck"));
        if (getIntent().getBooleanExtra("grant", false)) share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(share);
        finish();
    }
}
