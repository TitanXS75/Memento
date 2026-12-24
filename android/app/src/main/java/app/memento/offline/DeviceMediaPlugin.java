package app.memento.offline;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Size;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Logger;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import android.os.Environment;

@CapacitorPlugin(
    name = "DeviceMedia",
    permissions = {
        @Permission(
            alias = "images",
            strings = { Manifest.permission.READ_MEDIA_IMAGES }
        ),
        @Permission(
            alias = "videos",
            strings = { Manifest.permission.READ_MEDIA_VIDEO }
        ),
        @Permission(
            alias = "storage",
            strings = { Manifest.permission.READ_EXTERNAL_STORAGE }
        )
    }
)
public class DeviceMediaPlugin extends Plugin {

    private static final int GRID_THUMB_MAX_DIM = 512;
    private static final int GRID_THUMB_QUALITY = 85;
    private static final int PREVIEW_MAX_DIM = 1280;
    private static final int PREVIEW_QUALITY = 90;

    private boolean isMediaAccessGranted() {
        Context ctx = getContext();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            boolean imagesGranted = ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
            boolean videosGranted = ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
            return imagesGranted || videosGranted;
        } else {
            return ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    @PluginMethod
    public void checkMediaPermissions(PluginCall call) {
        JSObject ret = new JSObject();
        boolean granted = isMediaAccessGranted();
        ret.put("granted", granted);
        ret.put("status", granted ? "granted" : "prompt");
        call.resolve(ret);
    }

    @PluginMethod
    public void requestMediaPermissions(PluginCall call) {
        if (isMediaAccessGranted()) {
            JSObject ret = new JSObject();
            ret.put("granted", true);
            ret.put("status", "granted");
            call.resolve(ret);
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissionForAliases(new String[] { "images", "videos" }, call, "mediaPermsCallback");
        } else {
            requestPermissionForAliases(new String[] { "storage" }, call, "mediaPermsCallback");
        }
    }

    @PermissionCallback
    public void mediaPermsCallback(PluginCall call) {
        boolean granted = isMediaAccessGranted();
        JSObject ret = new JSObject();
        ret.put("granted", granted);
        ret.put("status", granted ? "granted" : "denied");
        call.resolve(ret);
    }

    @PluginMethod
    public void getStorageSummary(PluginCall call) {
        Context ctx = getContext();
        ContentResolver resolver = ctx.getContentResolver();

        long photosCount = 0;
        long photosBytes = 0;
        long videosCount = 0;
        long videosBytes = 0;

        if (isMediaAccessGranted()) {
            // Count photos and sum sizes efficiently without loading any bitmaps
            try (Cursor cursor = resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[] { MediaStore.Images.Media.SIZE },
                null,
                null,
                null
            )) {
                if (cursor != null) {
                    int sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE);
                    while (cursor.moveToNext()) {
                        photosCount++;
                        if (sizeCol >= 0) {
                            photosBytes += cursor.getLong(sizeCol);
                        }
                    }
                }
            } catch (Throwable e) {
                Logger.error("DeviceMediaPlugin getStorageSummary photos failed", e);
            }

            // Count videos and sum sizes efficiently
            try (Cursor cursor = resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                new String[] { MediaStore.Video.Media.SIZE },
                null,
                null,
                null
            )) {
                if (cursor != null) {
                    int sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE);
                    while (cursor.moveToNext()) {
                        videosCount++;
                        if (sizeCol >= 0) {
                            videosBytes += cursor.getLong(sizeCol);
                        }
                    }
                }
            } catch (Throwable e) {
                Logger.error("DeviceMediaPlugin getStorageSummary videos failed", e);
            }
        }

        JSObject res = new JSObject();
        res.put("photosCount", photosCount);
        res.put("photosBytes", photosBytes);
        res.put("videosCount", videosCount);
        res.put("videosBytes", videosBytes);
        call.resolve(res);
    }

    @PluginMethod
    public void getDeviceMedia(PluginCall call) {
        String type = call.getString("type", "all");
        int limit = call.getInt("limit", 100);
        boolean includeThumbnails = call.getBoolean("includeThumbnails", true);

        // Cap limit to 150 to keep bridge JSON payload safe and performant
        if (limit > 150) {
            limit = 150;
        }

        JSObject result = new JSObject();
        JSArray imagesArray = new JSArray();
        JSArray videosArray = new JSArray();

        Context ctx = getContext();
        ContentResolver resolver = ctx.getContentResolver();

        // 1. Fetch Images
        if ("all".equals(type) || "images".equals(type)) {
            Uri imagesUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            String[] projection = new String[] {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.DATE_TAKEN,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT,
                MediaStore.Images.Media.ORIENTATION
            };
            String sortOrder = MediaStore.Images.Media.DATE_TAKEN + " DESC, " + MediaStore.Images.Media.DATE_ADDED + " DESC";

            try (Cursor cursor = resolver.query(imagesUri, projection, null, null, sortOrder)) {
                if (cursor != null) {
                    int idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
                    int nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME);
                    int sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE);
                    int dateAddedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED);
                    int dateTakenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN);
                    int mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE);
                    int widthCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH);
                    int heightCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT);
                    int orientCol = cursor.getColumnIndex(MediaStore.Images.Media.ORIENTATION);

                    int count = 0;
                    while (cursor.moveToNext() && count < limit) {
                        long id = cursor.getLong(idCol);
                        String name = nameCol >= 0 ? cursor.getString(nameCol) : null;
                        long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0;
                        long dateAdded = dateAddedCol >= 0 ? cursor.getLong(dateAddedCol) : 0;
                        long dateTaken = dateTakenCol >= 0 ? cursor.getLong(dateTakenCol) : 0;
                        String mime = mimeCol >= 0 ? cursor.getString(mimeCol) : "image/jpeg";
                        int width = widthCol >= 0 ? cursor.getInt(widthCol) : 0;
                        int height = heightCol >= 0 ? cursor.getInt(heightCol) : 0;
                        int orient = orientCol >= 0 ? cursor.getInt(orientCol) : 0;

                        long timestamp = dateTaken > 0 ? dateTaken : (dateAdded * 1000L);
                        Uri itemUri = ContentUris.withAppendedId(imagesUri, id);

                        JSObject item = new JSObject();
                        item.put("id", String.valueOf(id));
                        item.put("name", name != null ? name : "IMG_" + id + ".jpg");
                        item.put("size", size);
                        item.put("date", timestamp);
                        item.put("mimeType", mime != null ? mime : "image/jpeg");
                        item.put("type", "photo");
                        item.put("width", width);
                        item.put("height", height);
                        item.put("orientation", orient);
                        item.put("uri", itemUri.toString());

                        if (includeThumbnails) {
                            String thumb = resolveThumbnailPath(
                                ctx, resolver, itemUri, "img", id, size, false, orient,
                                GRID_THUMB_MAX_DIM, GRID_THUMB_QUALITY
                            );
                            if (thumb != null) {
                                item.put("thumbnail", thumb);
                            }
                        }

                        imagesArray.put(item);
                        count++;
                    }
                }
            } catch (Throwable e) {
                Logger.error("DeviceMediaPlugin query images failed", e);
            }
        }

        // 2. Fetch Videos
        if ("all".equals(type) || "videos".equals(type)) {
            Uri videosUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            String[] projection = new String[] {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.DATE_TAKEN,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT
            };
            String sortOrder = MediaStore.Video.Media.DATE_TAKEN + " DESC, " + MediaStore.Video.Media.DATE_ADDED + " DESC";

            try (Cursor cursor = resolver.query(videosUri, projection, null, null, sortOrder)) {
                if (cursor != null) {
                    int idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
                    int nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME);
                    int sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE);
                    int dateAddedCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED);
                    int dateTakenCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_TAKEN);
                    int mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE);
                    int durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION);
                    int widthCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH);
                    int heightCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT);

                    int count = 0;
                    while (cursor.moveToNext() && count < limit) {
                        long id = cursor.getLong(idCol);
                        String name = nameCol >= 0 ? cursor.getString(nameCol) : null;
                        long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0;
                        long dateAdded = dateAddedCol >= 0 ? cursor.getLong(dateAddedCol) : 0;
                        long dateTaken = dateTakenCol >= 0 ? cursor.getLong(dateTakenCol) : 0;
                        String mime = mimeCol >= 0 ? cursor.getString(mimeCol) : "video/mp4";
                        long duration = durCol >= 0 ? cursor.getLong(durCol) : 0;
                        int width = widthCol >= 0 ? cursor.getInt(widthCol) : 0;
                        int height = heightCol >= 0 ? cursor.getInt(heightCol) : 0;

                        long timestamp = dateTaken > 0 ? dateTaken : (dateAdded * 1000L);
                        Uri itemUri = ContentUris.withAppendedId(videosUri, id);

                        JSObject item = new JSObject();
                        item.put("id", String.valueOf(id));
                        item.put("name", name != null ? name : "VID_" + id + ".mp4");
                        item.put("size", size);
                        item.put("date", timestamp);
                        item.put("mimeType", mime != null ? mime : "video/mp4");
                        item.put("duration", duration);
                        item.put("width", width);
                        item.put("height", height);
                        item.put("type", "video");
                        item.put("uri", itemUri.toString());

                        if (includeThumbnails) {
                            String thumb = resolveThumbnailPath(
                                ctx, resolver, itemUri, "vid", id, size, true, 0,
                                GRID_THUMB_MAX_DIM, GRID_THUMB_QUALITY
                            );
                            if (thumb != null) {
                                item.put("thumbnail", thumb);
                            }
                        }

                        videosArray.put(item);
                        count++;
                    }
                }
            } catch (Throwable e) {
                Logger.error("DeviceMediaPlugin query videos failed", e);
            }
        }

        result.put("images", imagesArray);
        result.put("videos", videosArray);
        call.resolve(result);
    }

    @PluginMethod
    public void getMediaPreview(PluginCall call) {
        String uriStr = call.getString("uri");
        if (uriStr == null || uriStr.isEmpty()) {
            call.reject("URI is required");
            return;
        }

        String idStr = call.getString("id", "0");
        long id;
        try {
            id = Long.parseLong(idStr);
        } catch (NumberFormatException ignored) {
            id = Math.abs((long) uriStr.hashCode());
        }

        long size = call.getData().optLong("size", 0L);
        boolean isVideo = "video".equals(call.getString("type", "photo"));
        int orientation = call.getInt("orientation", 0);
        int maxSize = call.getInt("maxSize", PREVIEW_MAX_DIM);
        maxSize = Math.max(512, Math.min(maxSize, 1920));

        Context ctx = getContext();
        Uri uri = Uri.parse(uriStr);
        String prefix = isVideo ? "vprev" : "iprev";
        String path = resolveThumbnailPath(
            ctx,
            ctx.getContentResolver(),
            uri,
            prefix,
            id,
            size,
            isVideo,
            orientation,
            maxSize,
            PREVIEW_QUALITY
        );

        JSObject res = new JSObject();
        if (path != null) {
            res.put("thumbnail", path);
        }
        call.resolve(res);
    }

    private String resolveThumbnailPath(
        Context ctx,
        ContentResolver resolver,
        Uri uri,
        String prefix,
        long id,
        long size,
        boolean isVideo,
        int orientation,
        int maxDim,
        int quality
    ) {
        File thumbsDir = new File(ctx.getCacheDir(), "thumbs");
        if (!thumbsDir.exists() && !thumbsDir.mkdirs()) {
            return null;
        }

        String filename = prefix + "_" + id + "_" + size + "_" + maxDim + ".jpg";
        File cacheFile = new File(thumbsDir, filename);
        if (cacheFile.exists() && cacheFile.length() > 0) {
            return cacheFile.getAbsolutePath();
        }

        File tempFile = new File(thumbsDir, filename + "." + Thread.currentThread().getId() + ".tmp");
        Bitmap bmp = null;
        try {
            int minAcceptable = Math.min(maxDim, 320);

            // 1. Android Q+: try system thumbnail loader first
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    bmp = resolver.loadThumbnail(uri, new Size(maxDim, maxDim), null);
                    if (bmp != null && Math.max(bmp.getWidth(), bmp.getHeight()) < minAcceptable) {
                        bmp.recycle();
                        bmp = null;
                    }
                } catch (Throwable ignored) {
                    if (bmp != null && !bmp.isRecycled()) {
                        bmp.recycle();
                    }
                    bmp = null;
                }
            }

            // 2. Fallback: decode directly from original media (crisp on all API levels & OEMs)
            if (bmp == null) {
                if (isVideo) {
                    bmp = decodeVideoFrame(ctx, uri, maxDim);
                } else {
                    bmp = decodeSampledImage(resolver, uri, maxDim, orientation);
                }
            }

            if (bmp == null) {
                return null;
            }

            // 3. Scale largest edge down to maxDim while preserving aspect ratio
            int bw = bmp.getWidth();
            int bh = bmp.getHeight();
            int largest = Math.max(bw, bh);
            if (largest > maxDim && bw > 0 && bh > 0) {
                float scale = (float) maxDim / (float) largest;
                int targetW = Math.max(1, Math.round(bw * scale));
                int targetH = Math.max(1, Math.round(bh * scale));
                Bitmap scaled = Bitmap.createScaledBitmap(bmp, targetW, targetH, true);
                if (scaled != bmp) {
                    bmp.recycle();
                    bmp = scaled;
                }
            }

            // 4. Compress and write atomically to disk cache
            try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                boolean ok = bmp.compress(Bitmap.CompressFormat.JPEG, quality, fos);
                fos.flush();
                if (!ok) {
                    tempFile.delete();
                    return null;
                }
            }

            if (!tempFile.renameTo(cacheFile)) {
                tempFile.delete();
                if (cacheFile.exists() && cacheFile.length() > 0) {
                    return cacheFile.getAbsolutePath();
                }
                return null;
            }

            return cacheFile.getAbsolutePath();
        } catch (Throwable e) {
            if (tempFile.exists()) {
                tempFile.delete();
            }
            Logger.warn("DeviceMediaPlugin thumbnail failed for " + uri + ": " + e.getMessage());
            return null;
        } finally {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    private Bitmap decodeSampledImage(ContentResolver resolver, Uri uri, int maxDim, int orientation) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = resolver.openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int inSampleSize = 1;
            int maxOut = Math.max(bounds.outWidth, bounds.outHeight);
            while ((maxOut / inSampleSize) > maxDim * 2) {
                inSampleSize *= 2;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = inSampleSize;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded;
            try (InputStream is = resolver.openInputStream(uri)) {
                if (is == null) return null;
                decoded = BitmapFactory.decodeStream(is, null, opts);
            }
            if (decoded == null) return null;

            int rotation = ((orientation % 360) + 360) % 360;
            if (rotation != 0) {
                Matrix matrix = new Matrix();
                matrix.postRotate(rotation);
                Bitmap rotated = Bitmap.createBitmap(
                    decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true
                );
                if (rotated != decoded) {
                    decoded.recycle();
                    decoded = rotated;
                }
            }
            return decoded;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Bitmap decodeVideoFrame(Context ctx, Uri uri, int maxDim) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(ctx, uri);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                Bitmap scaled = retriever.getScaledFrameAtTime(
                    -1L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    maxDim,
                    maxDim
                );
                if (scaled != null) return scaled;
            }
            Bitmap frame = retriever.getFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame != null) return frame;
            return retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {
            }
        }
    }

    @PluginMethod
    public void readMediaFile(PluginCall call) {
        String uriStr = call.getString("uri");
        if (uriStr == null || uriStr.isEmpty()) {
            call.reject("URI is required");
            return;
        }

        try {
            Uri uri = Uri.parse(uriStr);
            ContentResolver resolver = getContext().getContentResolver();
            try (InputStream is = resolver.openInputStream(uri)) {
                if (is == null) {
                    call.reject("Could not open media stream");
                    return;
                }
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] temp = new byte[32768];
                int read;
                while ((read = is.read(temp, 0, temp.length)) != -1) {
                    buffer.write(temp, 0, read);
                }
                buffer.flush();
                byte[] fileBytes = buffer.toByteArray();
                String base64 = Base64.encodeToString(fileBytes, Base64.NO_WRAP);
                JSObject result = new JSObject();
                result.put("data", base64);
                result.put("size", fileBytes.length);
                call.resolve(result);
            }
        } catch (Exception e) {
            Logger.error("DeviceMediaPlugin readMediaFile failed for " + uriStr, e);
            call.reject("Failed reading media file: " + e.getMessage());
        }
    }

    @PluginMethod
    public void shareZipFile(PluginCall call) {
        String base64Data = call.getString("data");
        String filename = call.getString("filename", "memento_archive.zip");
        String title = call.getString("title", "Share Archive");

        if (base64Data == null || base64Data.isEmpty()) {
            call.reject("Data is required");
            return;
        }

        try {
            byte[] zipBytes = Base64.decode(base64Data, Base64.NO_WRAP);
            Context ctx = getContext();
            File cacheDir = new File(ctx.getCacheDir(), "archives");
            if (!cacheDir.exists()) {
                cacheDir.mkdirs();
            }
            File zipFile = new File(cacheDir, filename);
            try (FileOutputStream fos = new FileOutputStream(zipFile)) {
                fos.write(zipBytes);
                fos.flush();
            }

            Uri contentUri = FileProvider.getUriForFile(
                ctx,
                ctx.getPackageName() + ".fileprovider",
                zipFile
            );

            Intent sendIntent = new Intent(Intent.ACTION_SEND);
            sendIntent.setType("application/zip");
            sendIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            sendIntent.putExtra(Intent.EXTRA_SUBJECT, title);
            sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            sendIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            Intent chooser = Intent.createChooser(sendIntent, title);
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(chooser);

            JSObject res = new JSObject();
            res.put("success", true);
            call.resolve(res);
        } catch (Exception e) {
            Logger.error("DeviceMediaPlugin shareZipFile failed", e);
            call.reject("Failed sharing zip: " + e.getMessage());
        }
    }

    @PluginMethod
    public void saveZipFile(PluginCall call) {
        String base64Data = call.getString("data");
        String filename = call.getString("filename", "memento_archive.zip");
        if (base64Data == null || base64Data.isEmpty()) {
            call.reject("Data is required");
            return;
        }

        try {
            byte[] zipBytes = Base64.decode(base64Data, Base64.NO_WRAP);
            File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File target = new File(downloadsDir, filename);
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(zipBytes);
                fos.flush();
            }
            JSObject res = new JSObject();
            res.put("success", true);
            res.put("path", target.getAbsolutePath());
            call.resolve(res);
        } catch (Exception e) {
            Logger.error("DeviceMediaPlugin saveZipFile failed", e);
            call.reject("Failed saving zip: " + e.getMessage());
        }
    }
}
