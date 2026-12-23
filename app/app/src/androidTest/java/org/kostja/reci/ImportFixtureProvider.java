package org.kostja.reci;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

// This provider runs under the test APK's UID, outside the instrumentation process.
public class ImportFixtureProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "modern.apkg".equals(uri.getLastPathSegment()) ? "application/octet-stream" : "text/tab-separated-values"; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        if (projection != null && OpenableColumns.SIZE.equals(projection[0])) throw new IllegalArgumentException("Unknown column");
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME});
        cursor.addRow(new String[] {uri.getLastPathSegment()});
        return cursor;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File file = new File(getContext().getCacheDir(), "fixture.tsv");
        try (InputStream input = getContext().getAssets().open("modern.apkg".equals(uri.getLastPathSegment()) ? "anki/modern.apkg" : "anki/pair.tsv");
             OutputStream output = new FileOutputStream(file)) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } catch (IOException e) { throw new FileNotFoundException(e.toString()); }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
