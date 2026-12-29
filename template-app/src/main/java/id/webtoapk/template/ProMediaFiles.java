package id.webtoapk.template;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;
import androidx.core.content.FileProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Kelompok camera_audio (11) dan files (14). */
final class ProMediaFiles {
    private final ProBridge bridge;
    private final Activity act;

    private TextureView previewView;
    private CameraDevice previewCamera;
    private CameraCaptureSession previewSession;
    private String torchCameraId;
    private boolean torchOn;

    private MediaRecorder recorder;
    private File recordingFile;
    private long recordingStartedAt;
    private File lastAudioFile;

    private TextToSpeech tts;
    private boolean ttsReady;
    private final List<Runnable> ttsPending = new ArrayList<>();

    private String lastAppFileError;

    ProMediaFiles(ProBridge bridge) {
        this.bridge = bridge;
        this.act = bridge.act;
    }

    void destroy() {
        stopCameraPreviewInternal();
        stopRecordingQuietly();
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (Exception ignored) {}
            tts = null;
        }
        if (torchOn && torchCameraId != null) {
            try {
                CameraManager cm = (CameraManager)
                        act.getSystemService(Context.CAMERA_SERVICE);
                if (cm != null) cm.setTorchMode(torchCameraId, false);
            } catch (Exception ignored) {}
        }
    }

    boolean handle(String method, BridgeUtil.Args a, ProBridge.Cb cb) {
        switch (method) {
            case "capturePhoto": capturePhoto(a, cb); return true;
            case "compressImage": compressImage(a, cb); return true;
            case "startCameraPreview": startCameraPreview(a, cb); return true;
            case "stopCameraPreview":
                stopCameraPreviewInternal();
                cb.ok(true);
                return true;
            case "setTorch": setTorch(a, cb); return true;
            case "startAudioRecording": startAudioRecording(a, cb); return true;
            case "stopAudioRecording": stopAudioRecording(a, cb); return true;
            case "getAudioFileBase64": getAudioFileBase64(a, cb); return true;
            case "speak": speak(a, cb); return true;
            case "stopSpeaking":
                if (tts != null) tts.stop();
                cb.ok(true);
                return true;
            case "getVoices": getVoices(cb); return true;

            case "pickFile": pickFile(a, cb, false); return true;
            case "pickMedia": pickFile(a, cb, true); return true;
            case "writeFile": writeFile(a, cb); return true;
            case "saveToGallery": saveToGallery(a, cb); return true;
            case "queryMedia": queryMedia(a, cb); return true;
            case "readMediaFile": readMediaFile(a, cb); return true;
            case "readAppFile": readAppFile(a, cb); return true;
            case "writeAppFile": writeAppFile(a, cb); return true;
            case "deleteAppFile": deleteAppFile(a, cb); return true;
            case "listAppFiles": listAppFiles(a, cb); return true;
            case "lastAppFileError": cb.ok(lastAppFileError); return true;
            case "httpGet": httpGet(a, cb); return true;
            case "downloadBlobUrl": downloadBlobUrl(a, cb); return true;
            case "downloadDataUri": downloadDataUri(a, cb); return true;
            default: return false;
        }
    }

    // ---- Kamera ----
    private void capturePhoto(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.ensurePermissions(new String[]{Manifest.permission.CAMERA}, cb, () -> {
            try {
                File dir = new File(act.getCacheDir(), "camera");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("Folder kamera tidak bisa dibuat");
                }
                File photo = File.createTempFile("foto-", ".jpg", dir);
                Uri uri = FileProvider.getUriForFile(act,
                        act.getPackageName() + ".fileprovider", photo);
                Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
                intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (intent.resolveActivity(act.getPackageManager()) == null) {
                    cb.err("no_app_found", "Aplikasi kamera tidak ditemukan.");
                    return;
                }
                bridge.startForResult(intent, (resultCode, data) -> {
                    if (resultCode != Activity.RESULT_OK || !photo.exists()
                            || photo.length() == 0) {
                        cb.err("cancelled", "Pengambilan foto dibatalkan.");
                        return;
                    }
                    bridge.io.execute(() -> {
                        try {
                            JSONObject o = imageFileJson(photo, uri.toString(),
                                    a.b("includeBase64", true),
                                    a.i("maxWidth", 1600), a.i("quality", 85));
                            cb.ok(o);
                        } catch (Exception e) {
                            cb.err("native_error", BridgeUtil.errMessage(e));
                        }
                    });
                });
            } catch (Exception e) {
                cb.err("native_error", BridgeUtil.errMessage(e));
            }
        });
    }

    private JSONObject imageFileJson(File file, String uri, boolean includeBase64,
                                     int maxWidth, int quality) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        JSONObject o = BridgeUtil.json(
                "uri", uri,
                "path", file.getAbsolutePath(),
                "name", file.getName(),
                "mime", "image/jpeg",
                "size", file.length(),
                "width", bounds.outWidth,
                "height", bounds.outHeight);
        if (includeBase64) {
            byte[] bytes = encodeImageFile(file, maxWidth, quality,
                    Bitmap.CompressFormat.JPEG);
            BridgeUtil.put(o, "base64", BridgeUtil.b64(bytes));
            BridgeUtil.put(o, "dataUri", "data:image/jpeg;base64,"
                    + BridgeUtil.b64(bytes));
        }
        return o;
    }

    private byte[] encodeImageFile(File file, int maxWidth, int quality,
                                   Bitmap.CompressFormat format) throws Exception {
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (bitmap == null) throw new IllegalStateException("Gambar tidak bisa dibaca");
        return encodeBitmap(bitmap, maxWidth, 0, quality, format);
    }

    private byte[] encodeBitmap(Bitmap bitmap, int maxWidth, int maxHeight,
                                int quality, Bitmap.CompressFormat format)
            throws Exception {
        Bitmap work = bitmap;
        double scale = 1.0;
        if (maxWidth > 0 && bitmap.getWidth() > maxWidth) {
            scale = Math.min(scale, (double) maxWidth / bitmap.getWidth());
        }
        if (maxHeight > 0 && bitmap.getHeight() > maxHeight) {
            scale = Math.min(scale, (double) maxHeight / bitmap.getHeight());
        }
        if (scale < 1.0) {
            work = Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, (int) Math.round(bitmap.getWidth() * scale)),
                    Math.max(1, (int) Math.round(bitmap.getHeight() * scale)), true);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        work.compress(format, Math.max(1, Math.min(100, quality)), out);
        if (work != bitmap) work.recycle();
        return out.toByteArray();
    }

    private void compressImage(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.io.execute(() -> {
            try {
                Bitmap bitmap = null;
                String base64 = a.s("base64", 0, null);
                String uriText = a.s("uri", null);
                String path = a.s("path", null);
                if (base64 != null) {
                    byte[] bytes = BridgeUtil.unb64(base64);
                    bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                } else if (uriText != null) {
                    try (InputStream in = act.getContentResolver()
                            .openInputStream(Uri.parse(uriText))) {
                        bitmap = BitmapFactory.decodeStream(in);
                    }
                } else if (path != null) {
                    bitmap = BitmapFactory.decodeFile(path);
                }
                if (bitmap == null) {
                    cb.err("invalid_arguments",
                            "Berikan base64, uri, atau path gambar yang valid.");
                    return;
                }
                String formatName = a.s("format", "jpeg").toLowerCase(Locale.US);
                Bitmap.CompressFormat format;
                String mime;
                if ("png".equals(formatName)) {
                    format = Bitmap.CompressFormat.PNG; mime = "image/png";
                } else if ("webp".equals(formatName)) {
                    format = Build.VERSION.SDK_INT >= 30
                            ? Bitmap.CompressFormat.WEBP_LOSSY
                            : Bitmap.CompressFormat.WEBP;
                    mime = "image/webp";
                } else {
                    format = Bitmap.CompressFormat.JPEG; mime = "image/jpeg";
                }
                int maxWidth = a.i("maxWidth", 1600);
                int maxHeight = a.i("maxHeight", 0);
                byte[] bytes = encodeBitmap(bitmap, maxWidth, maxHeight,
                        a.i("quality", 85), format);
                double scale = 1.0;
                if (maxWidth > 0 && bitmap.getWidth() > maxWidth) {
                    scale = Math.min(scale, (double) maxWidth / bitmap.getWidth());
                }
                if (maxHeight > 0 && bitmap.getHeight() > maxHeight) {
                    scale = Math.min(scale, (double) maxHeight / bitmap.getHeight());
                }
                cb.ok(BridgeUtil.json(
                        "base64", BridgeUtil.b64(bytes),
                        "dataUri", "data:" + mime + ";base64," + BridgeUtil.b64(bytes),
                        "mime", mime,
                        "size", bytes.length,
                        "width", Math.max(1, (int) Math.round(bitmap.getWidth() * scale)),
                        "height", Math.max(1,
                                (int) Math.round(bitmap.getHeight() * scale)),
                        "originalWidth", bitmap.getWidth(),
                        "originalHeight", bitmap.getHeight()));
                bitmap.recycle();
            } catch (Exception e) {
                cb.err("native_error", BridgeUtil.errMessage(e));
            }
        });
    }

    private void startCameraPreview(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.ensurePermissions(new String[]{Manifest.permission.CAMERA}, cb, () -> {
            stopCameraPreviewInternal();
            String facing = a.s("facing", "back");
            int widthDp = a.i("width", 160);
            int heightDp = a.i("height", 120);
            int xDp = a.i("x", 16);
            int yDp = a.i("y", 16);
            boolean bottom = "bottom".equalsIgnoreCase(a.s("position", "top"));
            float density = act.getResources().getDisplayMetrics().density;
            previewView = new TextureView(act);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    Math.round(widthDp * density), Math.round(heightDp * density),
                    Gravity.TOP | Gravity.START);
            lp.leftMargin = Math.round(xDp * density);
            if (bottom) {
                lp.gravity = Gravity.BOTTOM | Gravity.START;
                lp.bottomMargin = Math.round(yDp * density);
            } else {
                lp.topMargin = Math.round(yDp * density);
            }
            bridge.root.addView(previewView, lp);
            previewView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(
                        SurfaceTexture surface, int w, int h) {
                    openPreviewCamera(facing, surface, cb);
                }
                @Override public void onSurfaceTextureSizeChanged(
                        SurfaceTexture surface, int w, int h) {}
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                    stopCameraPreviewInternal();
                    return true;
                }
                @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
            });
            if (previewView.isAvailable()) {
                openPreviewCamera(facing, previewView.getSurfaceTexture(), cb);
            }
        });
    }

    private void openPreviewCamera(String facing, SurfaceTexture texture,
                                   ProBridge.Cb cb) {
        try {
            CameraManager cm = (CameraManager) act.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) {
                cb.err("not_supported", "Kamera tidak tersedia.");
                return;
            }
            String chosenId = null;
            int wantFacing = "front".equalsIgnoreCase(facing)
                    ? CameraCharacteristics.LENS_FACING_FRONT
                    : CameraCharacteristics.LENS_FACING_BACK;
            for (String id : cm.getCameraIdList()) {
                Integer lens = cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (lens != null && lens == wantFacing) { chosenId = id; break; }
                if (chosenId == null) chosenId = id;
            }
            if (chosenId == null) {
                cb.err("not_supported", "Tidak ada kamera.");
                return;
            }
            StreamConfigurationMap map = cm.getCameraCharacteristics(chosenId)
                    .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size previewSize = new Size(640, 480);
            if (map != null) {
                Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
                if (sizes != null) {
                    for (Size s : sizes) {
                        if (s.getWidth() <= 1280 && s.getWidth() >= previewSize.getWidth()) {
                            previewSize = s;
                        }
                    }
                }
            }
            texture.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            final Size chosenSize = previewSize;
            final String cameraId = chosenId;
            cm.openCamera(chosenId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    previewCamera = camera;
                    try {
                        Surface surface = new Surface(texture);
                        CaptureRequest.Builder builder = camera.createCaptureRequest(
                                CameraDevice.TEMPLATE_PREVIEW);
                        builder.addTarget(surface);
                        camera.createCaptureSession(
                                Collections.singletonList(surface),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(
                                            CameraCaptureSession session) {
                                        previewSession = session;
                                        try {
                                            session.setRepeatingRequest(
                                                    builder.build(), null, bridge.main);
                                            bridge.emit("cameraPreview",
                                                    BridgeUtil.json("started", true,
                                                            "cameraId", cameraId,
                                                            "width", chosenSize.getWidth(),
                                                            "height", chosenSize.getHeight()));
                                            cb.ok(BridgeUtil.json("started", true,
                                                    "cameraId", cameraId,
                                                    "width", chosenSize.getWidth(),
                                                    "height", chosenSize.getHeight()));
                                        } catch (CameraAccessException e) {
                                            cb.err("camera_error",
                                                    BridgeUtil.errMessage(e));
                                        }
                                    }
                                    @Override public void onConfigureFailed(
                                            CameraCaptureSession session) {
                                        cb.err("camera_error",
                                                "Sesi pratinjau kamera gagal.");
                                    }
                                }, bridge.main);
                    } catch (CameraAccessException e) {
                        cb.err("camera_error", BridgeUtil.errMessage(e));
                    }
                }
                @Override public void onDisconnected(CameraDevice camera) {
                    camera.close();
                    if (previewCamera == camera) previewCamera = null;
                }
                @Override public void onError(CameraDevice camera, int error) {
                    camera.close();
                    if (previewCamera == camera) previewCamera = null;
                    cb.err("camera_error", "Kamera error: " + error);
                }
            }, bridge.main);
        } catch (SecurityException e) {
            cb.err("permission_denied", BridgeUtil.errMessage(e));
        } catch (Exception e) {
            cb.err("camera_error", BridgeUtil.errMessage(e));
        }
    }

    private void stopCameraPreviewInternal() {
        try { if (previewSession != null) previewSession.close(); }
        catch (Exception ignored) {}
        previewSession = null;
        try { if (previewCamera != null) previewCamera.close(); }
        catch (Exception ignored) {}
        previewCamera = null;
        if (previewView != null) {
            bridge.root.removeView(previewView);
            previewView = null;
        }
    }

    private void setTorch(BridgeUtil.Args a, ProBridge.Cb cb) {
        boolean on = a.b("enabled", 0, a.b("on", true));
        try {
            CameraManager cm = (CameraManager) act.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) {
                cb.err("not_supported", "Kamera/senter tidak tersedia.");
                return;
            }
            if (torchCameraId == null) {
                for (String id : cm.getCameraIdList()) {
                    Boolean flash = cm.getCameraCharacteristics(id)
                            .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    if (flash != null && flash) { torchCameraId = id; break; }
                }
            }
            if (torchCameraId == null) {
                cb.err("not_supported", "Perangkat tidak punya lampu senter.");
                return;
            }
            cm.setTorchMode(torchCameraId, on);
            torchOn = on;
            cb.ok(BridgeUtil.json("torchOn", on, "cameraId", torchCameraId));
        } catch (Exception e) {
            cb.err("camera_error", BridgeUtil.errMessage(e));
        }
    }

    // ---- Audio ----
    private void startAudioRecording(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.ensurePermissions(new String[]{Manifest.permission.RECORD_AUDIO}, cb, () -> {
            if (recorder != null) {
                cb.err("already_recording", "Perekaman sudah berjalan.");
                return;
            }
            try {
                File dir = new File(act.getCacheDir(), "audio");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("Folder audio tidak bisa dibuat");
                }
                recordingFile = new File(dir, "rekaman-" + System.currentTimeMillis()
                        + ".m4a");
                recorder = Build.VERSION.SDK_INT >= 31
                        ? new MediaRecorder(act) : new MediaRecorder();
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                recorder.setAudioEncodingBitRate(a.i("bitRate", 128000));
                recorder.setAudioSamplingRate(a.i("sampleRate", 44100));
                recorder.setOutputFile(recordingFile.getAbsolutePath());
                recorder.prepare();
                recorder.start();
                recordingStartedAt = System.currentTimeMillis();
                cb.ok(BridgeUtil.json("recording", true,
                        "path", recordingFile.getAbsolutePath()));
            } catch (Exception e) {
                stopRecordingQuietly();
                cb.err("recording_failed", BridgeUtil.errMessage(e));
            }
        });
    }

    private void stopRecordingQuietly() {
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) {}
            try { recorder.release(); } catch (Exception ignored) {}
            recorder = null;
        }
    }

    private void stopAudioRecording(BridgeUtil.Args a, ProBridge.Cb cb) {
        if (recorder == null || recordingFile == null) {
            cb.err("not_recording", "Tidak ada perekaman yang berjalan.");
            return;
        }
        long duration = System.currentTimeMillis() - recordingStartedAt;
        File file = recordingFile;
        try {
            recorder.stop();
        } catch (Exception e) {
            stopRecordingQuietly();
            cb.err("recording_failed",
                    "Rekaman terlalu pendek atau gagal: " + BridgeUtil.errMessage(e));
            return;
        }
        try { recorder.release(); } catch (Exception ignored) {}
        recorder = null;
        lastAudioFile = file;
        bridge.io.execute(() -> {
            try {
                JSONObject o = BridgeUtil.json(
                        "path", file.getAbsolutePath(),
                        "uri", FileProvider.getUriForFile(act,
                                act.getPackageName() + ".fileprovider", file).toString(),
                        "name", file.getName(),
                        "mime", "audio/mp4",
                        "size", file.length(),
                        "durationMs", duration);
                if (a.b("includeBase64", false)) {
                    BridgeUtil.put(o, "base64", BridgeUtil.b64(
                            BridgeUtil.readFile(file, 25L * 1024 * 1024)));
                }
                cb.ok(o);
            } catch (Exception e) {
                cb.err("native_error", BridgeUtil.errMessage(e));
            }
        });
    }

    private void getAudioFileBase64(BridgeUtil.Args a, ProBridge.Cb cb) {
        String path = a.s("path", 0, null);
        File file = path != null ? new File(path) : lastAudioFile;
        if (file == null || !file.exists()) {
            cb.err("file_not_found", "File audio tidak ditemukan.");
            return;
        }
        bridge.io.execute(() -> {
            try {
                cb.ok(BridgeUtil.json(
                        "base64", BridgeUtil.b64(
                                BridgeUtil.readFile(file, 25L * 1024 * 1024)),
                        "mime", BridgeUtil.mimeOf(file.getName(), "audio/mp4"),
                        "name", file.getName(),
                        "size", file.length(),
                        "path", file.getAbsolutePath()));
            } catch (Exception e) {
                cb.err("native_error", BridgeUtil.errMessage(e));
            }
        });
    }

    private void ensureTts(Runnable ready, ProBridge.Cb cb) {
        if (tts != null && ttsReady) {
            ready.run();
            return;
        }
        ttsPending.add(ready);
        if (tts != null) return;
        tts = new TextToSpeech(act, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                List<Runnable> pending = new ArrayList<>(ttsPending);
                ttsPending.clear();
                for (Runnable r : pending) r.run();
            } else {
                ttsPending.clear();
                tts = null;
                cb.err("tts_unavailable", "Mesin text-to-speech tidak tersedia.");
            }
        });
    }

    private void speak(BridgeUtil.Args a, ProBridge.Cb cb) {
        String text = a.s("text", 0, "");
        if (text.isEmpty()) {
            cb.err("invalid_arguments", "Teks untuk diucapkan kosong.");
            return;
        }
        ensureTts(() -> {
            try {
                String lang = a.s("language", a.s("lang", null));
                if (lang != null) {
                    Locale locale = Locale.forLanguageTag(lang.replace('_', '-'));
                    tts.setLanguage(locale);
                }
                String voiceName = a.s("voice", null);
                if (voiceName != null && tts.getVoices() != null) {
                    for (Voice v : tts.getVoices()) {
                        if (v.getName().equals(voiceName)) { tts.setVoice(v); break; }
                    }
                }
                tts.setSpeechRate((float) a.d("rate", 1.0));
                tts.setPitch((float) a.d("pitch", 1.0));
                int queue = a.b("queue", false)
                        ? TextToSpeech.QUEUE_ADD : TextToSpeech.QUEUE_FLUSH;
                String id = "pro-" + System.nanoTime();
                tts.setOnUtteranceProgressListener(
                        new android.speech.tts.UtteranceProgressListener() {
                            @Override public void onStart(String utteranceId) {
                                bridge.emit("speech", BridgeUtil.json(
                                        "state", "started", "id", utteranceId));
                            }
                            @Override public void onDone(String utteranceId) {
                                bridge.emit("speech", BridgeUtil.json(
                                        "state", "done", "id", utteranceId));
                            }
                            @Override public void onError(String utteranceId) {
                                bridge.emit("speech", BridgeUtil.json(
                                        "state", "error", "id", utteranceId));
                            }
                        });
                int result = tts.speak(text, queue, null, id);
                if (result == TextToSpeech.SUCCESS) {
                    cb.ok(BridgeUtil.json("speaking", true, "id", id));
                } else {
                    cb.err("tts_failed", "Text-to-speech gagal mengucapkan teks.");
                }
            } catch (Exception e) {
                cb.err("tts_failed", BridgeUtil.errMessage(e));
            }
        }, cb);
    }

    private void getVoices(ProBridge.Cb cb) {
        ensureTts(() -> {
            JSONArray arr = new JSONArray();
            try {
                if (tts.getVoices() != null) {
                    for (Voice v : tts.getVoices()) {
                        arr.put(BridgeUtil.json(
                                "name", v.getName(),
                                "language", v.getLocale() == null ? null
                                        : v.getLocale().toLanguageTag(),
                                "quality", v.getQuality(),
                                "latency", v.getLatency(),
                                "networkRequired", v.isNetworkConnectionRequired()));
                    }
                }
            } catch (Exception ignored) {}
            cb.ok(arr);
        }, cb);
    }

    // ---- File ----
    private JSONObject uriFileJson(Uri uri, boolean includeBase64, long maxBytes)
            throws Exception {
        String name = null;
        long size = -1;
        try (Cursor c = act.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                name = c.getString(0);
                if (!c.isNull(1)) size = c.getLong(1);
            }
        } catch (Exception ignored) {}
        String mime = act.getContentResolver().getType(uri);
        JSONObject o = BridgeUtil.json(
                "uri", uri.toString(),
                "name", name,
                "mime", mime,
                "size", size);
        if (includeBase64) {
            if (size > maxBytes) {
                BridgeUtil.put(o, "base64", null);
                BridgeUtil.put(o, "tooLarge", true);
            } else {
                try (InputStream in = act.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalStateException("File tidak terbaca");
                    byte[] bytes = BridgeUtil.readAll(in, maxBytes);
                    BridgeUtil.put(o, "base64", BridgeUtil.b64(bytes));
                    BridgeUtil.put(o, "size", bytes.length);
                }
            }
        }
        return o;
    }

    private void pickFile(BridgeUtil.Args a, ProBridge.Cb cb, boolean media) {
        boolean multiple = a.b("multiple", false);
        Intent intent;
        if (media && Build.VERSION.SDK_INT >= 33) {
            intent = new Intent(MediaStore.ACTION_PICK_IMAGES);
            String type = a.s("type", "image");
            if ("video".equals(type)) intent.setType("video/*");
            else if ("all".equals(type)) intent.setType("*/*");
            else intent.setType("image/*");
            if (multiple) {
                intent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,
                        Math.max(2, Math.min(50, a.i("max", 10))));
            }
        } else {
            intent = new Intent(media ? Intent.ACTION_GET_CONTENT
                    : Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            JSONArray types = a.arr("types", -1);
            String type = a.s("type", media ? "image/*" : "*/*");
            if (types != null && types.length() > 0) {
                String[] mimeTypes = new String[types.length()];
                for (int i = 0; i < types.length(); i++) mimeTypes[i] = types.optString(i);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
            } else {
                intent.setType(type);
            }
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
        }
        bridge.startForResult(intent, (resultCode, data) -> {
            if (resultCode != Activity.RESULT_OK || data == null) {
                cb.err("cancelled", "Pemilihan file dibatalkan.");
                return;
            }
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    uris.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (uris.isEmpty()) {
                cb.err("cancelled", "Tidak ada file dipilih.");
                return;
            }
            bridge.io.execute(() -> {
                try {
                    boolean include = a.b("includeBase64", true);
                    long max = Math.max(1024,
                            a.l("maxBytes", 10L * 1024 * 1024));
                    JSONArray arr = new JSONArray();
                    for (Uri uri : uris) arr.put(uriFileJson(uri, include, max));
                    if (multiple) cb.ok(arr);
                    else cb.ok(arr.optJSONObject(0));
                } catch (Exception e) {
                    cb.err("native_error", BridgeUtil.errMessage(e));
                }
            });
        });
    }

    /** Simpan byte ke Downloads/Documents publik atau folder aplikasi. */
    private JSONObject saveBytes(String name, String mime, byte[] bytes,
                                 String directory) throws Exception {
        String safeName = BridgeUtil.sanitizeFileName(name, "berkas");
        String safeMime = mime == null ? BridgeUtil.mimeOf(safeName, null) : mime;
        String dir = directory == null ? "downloads" : directory.toLowerCase(Locale.US);
        if ("app".equals(dir) || Build.VERSION.SDK_INT < 29) {
            File base = "app".equals(dir)
                    ? new File(act.getFilesDir(), "pro-files")
                    : act.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (base == null) base = new File(act.getFilesDir(), "pro-files");
            File file = new File(base, safeName);
            BridgeUtil.writeFile(file, bytes);
            return BridgeUtil.json(
                    "name", safeName, "mime", safeMime, "size", bytes.length,
                    "path", file.getAbsolutePath(),
                    "uri", FileProvider.getUriForFile(act,
                            act.getPackageName() + ".fileprovider", file).toString(),
                    "directory", dir);
        }
        Uri collection;
        String relativePath;
        if ("documents".equals(dir)) {
            collection = MediaStore.Files.getContentUri("external");
            relativePath = Environment.DIRECTORY_DOCUMENTS;
        } else if ("pictures".equals(dir) || "gallery".equals(dir)) {
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            relativePath = Environment.DIRECTORY_PICTURES;
        } else if ("movies".equals(dir) || "videos".equals(dir)) {
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            relativePath = Environment.DIRECTORY_MOVIES;
        } else if ("music".equals(dir) || "audio".equals(dir)) {
            collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            relativePath = Environment.DIRECTORY_MUSIC;
        } else {
            collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            relativePath = Environment.DIRECTORY_DOWNLOADS;
            dir = "downloads";
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, safeName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, safeMime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = act.getContentResolver().insert(collection, values);
        if (uri == null) throw new IllegalStateException("MediaStore menolak file");
        try (OutputStream out = act.getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IllegalStateException("File tujuan tidak terbaca");
            out.write(bytes);
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        act.getContentResolver().update(uri, done, null, null);
        return BridgeUtil.json(
                "name", safeName, "mime", safeMime, "size", bytes.length,
                "uri", uri.toString(), "directory", dir,
                "relativePath", relativePath);
    }

    private byte[] contentBytes(BridgeUtil.Args a) throws Exception {
        String base64 = a.s("base64", null);
        if (base64 != null) return BridgeUtil.unb64(base64);
        String content = a.s("content", a.s("text", null));
        if (content != null) return BridgeUtil.utf8(content);
        String uriText = a.s("uri", null);
        if (uriText != null) {
            try (InputStream in = act.getContentResolver()
                    .openInputStream(Uri.parse(uriText))) {
                if (in == null) throw new IllegalStateException("URI tidak terbaca");
                return BridgeUtil.readAll(in, 50L * 1024 * 1024);
            }
        }
        String path = a.s("path", null);
        if (path != null) return BridgeUtil.readFile(new File(path), 50L * 1024 * 1024);
        throw new IllegalArgumentException(
                "Berikan content, base64, uri, atau path.");
    }

    private void writeFile(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.io.execute(() -> {
            try {
                String name = a.s("name", 0, a.s("fileName", "berkas.txt"));
                byte[] bytes = contentBytes(a);
                cb.ok(saveBytes(name, a.s("mime", null), bytes,
                        a.s("directory", "downloads")));
            } catch (IllegalArgumentException e) {
                cb.err("invalid_arguments", BridgeUtil.errMessage(e));
            } catch (Exception e) {
                cb.err("native_error", BridgeUtil.errMessage(e));
            }
        });
    }

    private void saveToGallery(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.io.execute(() -> {
            try {
                byte[] bytes = contentBytes(a);
                String mime = a.s("mime", null);
                String name = a.s("name", a.s("fileName", null));
                if (name == null) {
                    String ext = BridgeUtil.extOf(mime, "jpg");
                    name = "media-" + System.currentTimeMillis() + "." + ext;
                }
                if (mime == null) mime = BridgeUtil.mimeOf(name, "image/jpeg");
                String directory = mime.startsWith("video/") ? "movies" : "pictures";
                cb.ok(saveBytes(name, mime, bytes, directory));
            } catch (IllegalArgumentException e) {
                cb.err("invalid_arguments", BridgeUtil.errMessage(e));
            } catch (Exception e) {
                cb.err("native_error", BridgeUtil.errMessage(e));
            }
        });
    }

    private String mediaPermission(String type) {
        if (Build.VERSION.SDK_INT < 33) {
            return Manifest.permission.READ_EXTERNAL_STORAGE;
        }
        switch (type) {
            case "video": return Manifest.permission.READ_MEDIA_VIDEO;
            case "audio": return Manifest.permission.READ_MEDIA_AUDIO;
            default: return Manifest.permission.READ_MEDIA_IMAGES;
        }
    }

    private Uri mediaCollection(String type) {
        switch (type) {
            case "video": return MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            case "audio": return MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            default: return MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        }
    }

    private void queryMedia(BridgeUtil.Args a, ProBridge.Cb cb) {
        String type = a.s("type", 0, "image").toLowerCase(Locale.US);
        List<String> types = new ArrayList<>();
        if ("all".equals(type)) {
            types.add("image"); types.add("video"); types.add("audio");
        } else {
            types.add(type);
        }
        String[] perms = new String[types.size()];
        for (int i = 0; i < types.size(); i++) perms[i] = mediaPermission(types.get(i));
        bridge.ensurePermissions(perms, cb, () -> bridge.io.execute(() -> {
            try {
                int limit = Math.max(1, Math.min(500, a.i("limit", 50)));
                int offset = Math.max(0, a.i("offset", 0));
                JSONArray result = new JSONArray();
                for (String t : types) {
                    Uri collection = mediaCollection(t);
                    String[] projection = {
                            MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.MIME_TYPE,
                            MediaStore.MediaColumns.SIZE,
                            MediaStore.MediaColumns.DATE_ADDED,
                            MediaStore.MediaColumns.DATE_MODIFIED,
                            MediaStore.MediaColumns.WIDTH,
                            MediaStore.MediaColumns.HEIGHT,
                            MediaStore.MediaColumns.DURATION};
                    try (Cursor c = act.getContentResolver().query(collection,
                            projection, null, null,
                            MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
                        if (c == null) continue;
                        int skipped = 0;
                        while (c.moveToNext() && result.length() < limit) {
                            if (skipped < offset) { skipped++; continue; }
                            long id = c.getLong(0);
                            result.put(BridgeUtil.json(
                                    "id", id,
                                    "type", t,
                                    "name", c.getString(1),
                                    "mime", c.getString(2),
                                    "size", c.getLong(3),
                                    "dateAdded", c.getLong(4) * 1000L,
                                    "dateModified", c.getLong(5) * 1000L,
                                    "width", c.isNull(6) ? null : c.getInt(6),
                                    "height", c.isNull(7) ? null : c.getInt(7),
                                    "durationMs", c.isNull(8) ? null : c.getLong(8),
                                    "uri", ContentUris.withAppendedId(
                                            collection, id).toString()));
                        }
                    }
                }
                cb.ok(result);
            } catch (Exception e) {
                cb.err("native_error", BridgeUtil.errMessage(e));
            }
        }));
    }

    private void readMediaFile(BridgeUtil.Args a, ProBridge.Cb cb) {
        String uriText = a.s("uri", 0, null);
        long id = a.l("id", -1);
        String type = a.s("type", "image").toLowerCase(Locale.US);
        Uri uri = uriText != null ? Uri.parse(uriText)
                : id >= 0 ? ContentUris.withAppendedId(mediaCollection(type), id)
                : null;
        if (uri == null) {
            cb.err("invalid_arguments", "Berikan uri atau id media.");
            return;
        }
        bridge.ensurePermissions(new String[]{mediaPermission(type)}, cb,
                () -> bridge.io.execute(() -> {
                    try {
                        cb.ok(uriFileJson(uri, true,
                                Math.max(1024, a.l("maxBytes", 25L * 1024 * 1024))));
                    } catch (Exception e) {
                        cb.err("native_error", BridgeUtil.errMessage(e));
                    }
                }));
    }

    // ---- File aplikasi (folder privat) ----
    private File appFile(String path) throws Exception {
        File base = new File(act.getFilesDir(), "pro-files");
        if (!base.exists() && !base.mkdirs()) {
            throw new IllegalStateException("Folder file aplikasi tidak bisa dibuat");
        }
        String clean = path == null ? "" : path.replace('\\', '/');
        while (clean.startsWith("/")) clean = clean.substring(1);
        File file = new File(base, clean);
        String basePath = base.getCanonicalPath();
        String filePath = file.getCanonicalPath();
        if (!filePath.equals(basePath)
                && !filePath.startsWith(basePath + File.separator)) {
            throw new IllegalArgumentException("Path keluar dari folder aplikasi.");
        }
        return file;
    }

    private String relativeAppPath(File file) {
        String base = new File(act.getFilesDir(), "pro-files").getAbsolutePath();
        String path = file.getAbsolutePath();
        return path.startsWith(base) ? path.substring(base.length()).replaceFirst("^/", "")
                : file.getName();
    }

    private void readAppFile(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.io.execute(() -> {
            try {
                File file = appFile(a.s("path", 0, a.s("name", "")));
                if (!file.isFile()) {
                    lastAppFileError = "file_not_found: " + relativeAppPath(file);
                    cb.err("file_not_found", lastAppFileError);
                    return;
                }
                byte[] bytes = BridgeUtil.readFile(file,
                        Math.max(1024, a.l("maxBytes", 10L * 1024 * 1024)));
                boolean base64 = "base64".equalsIgnoreCase(a.s("encoding", "utf8"));
                JSONObject o = BridgeUtil.json(
                        "path", relativeAppPath(file),
                        "name", file.getName(),
                        "size", bytes.length,
                        "modifiedAt", file.lastModified(),
                        "encoding", base64 ? "base64" : "utf8");
                BridgeUtil.put(o, base64 ? "base64" : "content",
                        base64 ? BridgeUtil.b64(bytes) : BridgeUtil.utf8(bytes));
                lastAppFileError = null;
                cb.ok(o);
            } catch (Exception e) {
                lastAppFileError = BridgeUtil.errMessage(e);
                cb.err("native_error", lastAppFileError);
            }
        });
    }

    private void writeAppFile(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.io.execute(() -> {
            try {
                File file = appFile(a.s("path", 0, a.s("name", "")));
                if (file.getAbsolutePath().equals(
                        new File(act.getFilesDir(), "pro-files").getAbsolutePath())) {
                    throw new IllegalArgumentException("Nama file wajib diisi.");
                }
                byte[] bytes;
                String base64 = a.s("base64", null);
                if (base64 != null) bytes = BridgeUtil.unb64(base64);
                else bytes = BridgeUtil.utf8(a.s("content", 1, a.s("text", "")));
                if (a.b("append", false) && file.exists()) {
                    byte[] old = BridgeUtil.readFile(file, 50L * 1024 * 1024);
                    byte[] merged = new byte[old.length + bytes.length];
                    System.arraycopy(old, 0, merged, 0, old.length);
                    System.arraycopy(bytes, 0, merged, old.length, bytes.length);
                    bytes = merged;
                }
                BridgeUtil.writeFile(file, bytes);
                lastAppFileError = null;
                cb.ok(BridgeUtil.json(
                        "path", relativeAppPath(file),
                        "name", file.getName(),
                        "size", file.length(),
                        "modifiedAt", file.lastModified()));
            } catch (Exception e) {
                lastAppFileError = BridgeUtil.errMessage(e);
                cb.err("native_error", lastAppFileError);
            }
        });
    }

    private void deleteAppFile(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.io.execute(() -> {
            try {
                File file = appFile(a.s("path", 0, a.s("name", "")));
                boolean deleted = deleteRecursive(file);
                if (!deleted) {
                    lastAppFileError = "file_not_found: " + relativeAppPath(file);
                } else {
                    lastAppFileError = null;
                }
                cb.ok(BridgeUtil.json("deleted", deleted,
                        "path", relativeAppPath(file)));
            } catch (Exception e) {
                lastAppFileError = BridgeUtil.errMessage(e);
                cb.err("native_error", lastAppFileError);
            }
        });
    }

    private boolean deleteRecursive(File file) {
        if (!file.exists()) return false;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursive(child);
            }
        }
        return file.delete();
    }

    private void listAppFiles(BridgeUtil.Args a, ProBridge.Cb cb) {
        bridge.io.execute(() -> {
            try {
                File dir = appFile(a.s("path", 0, ""));
                JSONArray arr = new JSONArray();
                collectAppFiles(dir, a.b("recursive", false), arr);
                lastAppFileError = null;
                cb.ok(arr);
            } catch (Exception e) {
                lastAppFileError = BridgeUtil.errMessage(e);
                cb.err("native_error", lastAppFileError);
            }
        });
    }

    private void collectAppFiles(File dir, boolean recursive, JSONArray arr) {
        File[] children = dir.listFiles();
        if (children == null) return;
        java.util.Arrays.sort(children,
                (x, y) -> x.getName().compareToIgnoreCase(y.getName()));
        for (File child : children) {
            arr.put(BridgeUtil.json(
                    "path", relativeAppPath(child),
                    "name", child.getName(),
                    "directory", child.isDirectory(),
                    "size", child.isFile() ? child.length() : 0,
                    "modifiedAt", child.lastModified()));
            if (recursive && child.isDirectory()) {
                collectAppFiles(child, true, arr);
            }
        }
    }

    // ---- HTTP & unduhan ----
    private void httpGet(BridgeUtil.Args a, ProBridge.Cb cb) {
        String urlText = a.s("url", 0, null);
        if (urlText == null) {
            cb.err("invalid_arguments", "url wajib diisi.");
            return;
        }
        bridge.io.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlText);
                if (!"http".equals(url.getProtocol())
                        && !"https".equals(url.getProtocol())) {
                    cb.err("invalid_arguments", "Hanya URL http/https yang didukung.");
                    return;
                }
                conn = (HttpURLConnection) url.openConnection();
                String method = a.s("method", "GET").toUpperCase(Locale.US);
                conn.setRequestMethod(method);
                int timeout = (int) Math.max(1000,
                        Math.min(60000, a.l("timeoutMs", 20000)));
                conn.setConnectTimeout(timeout);
                conn.setReadTimeout(timeout);
                conn.setInstanceFollowRedirects(a.b("followRedirects", true));
                conn.setRequestProperty("User-Agent",
                        a.s("userAgent", "Vexnesia/1.0 AndroidAPI"));
                JSONObject headers = a.object("headers", -1);
                if (headers != null) {
                    JSONArray names = headers.names();
                    if (names != null) {
                        for (int i = 0; i < names.length(); i++) {
                            String key = names.optString(i);
                            conn.setRequestProperty(key, headers.optString(key));
                        }
                    }
                }
                String body = a.s("body", null);
                if (body != null && !"GET".equals(method) && !"HEAD".equals(method)) {
                    conn.setDoOutput(true);
                    try (OutputStream out = conn.getOutputStream()) {
                        out.write(BridgeUtil.utf8(body));
                    }
                }
                int status = conn.getResponseCode();
                InputStream in = status >= 400 ? conn.getErrorStream()
                        : conn.getInputStream();
                byte[] bytes = in == null ? new byte[0]
                        : BridgeUtil.readAll(in,
                                Math.max(1024, a.l("maxBytes", 5L * 1024 * 1024)));
                JSONObject responseHeaders = new JSONObject();
                for (Map.Entry<String, List<String>> entry
                        : conn.getHeaderFields().entrySet()) {
                    if (entry.getKey() != null && !entry.getValue().isEmpty()) {
                        BridgeUtil.put(responseHeaders, entry.getKey(),
                                entry.getValue().get(0));
                    }
                }
                String responseType = a.s("responseType", "text");
                JSONObject o = BridgeUtil.json(
                        "status", status,
                        "statusText", conn.getResponseMessage(),
                        "url", conn.getURL().toString(),
                        "headers", responseHeaders,
                        "size", bytes.length);
                if ("base64".equals(responseType)) {
                    BridgeUtil.put(o, "base64", BridgeUtil.b64(bytes));
                } else {
                    String text = BridgeUtil.utf8(bytes);
                    BridgeUtil.put(o, "body", text);
                    if ("json".equals(responseType)) {
                        try {
                            BridgeUtil.put(o, "json", new JSONObject(text));
                        } catch (Exception ignored) {
                            try {
                                BridgeUtil.put(o, "json", new JSONArray(text));
                            } catch (Exception ignored2) {}
                        }
                    }
                }
                cb.ok(o);
            } catch (Exception e) {
                cb.err("http_failed", BridgeUtil.errMessage(e));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void downloadBlobUrl(BridgeUtil.Args a, ProBridge.Cb cb) {
        // Jalur normal: JS bridge sudah membaca blob: di halaman dan mengirim
        // base64. Bila dipanggil dengan URL http(s), unduh langsung.
        String base64 = a.s("base64", null);
        String name = a.s("name", "download");
        if (base64 != null) {
            bridge.io.execute(() -> {
                try {
                    cb.ok(saveBytes(name, a.s("mime", null),
                            BridgeUtil.unb64(base64),
                            a.s("directory", "downloads")));
                } catch (Exception e) {
                    cb.err("native_error", BridgeUtil.errMessage(e));
                }
            });
            return;
        }
        String urlText = a.s("url", 0, null);
        if (urlText == null || urlText.startsWith("blob:")) {
            cb.err("invalid_arguments",
                    "blob: URL harus dibaca dari halaman; gunakan AndroidAPI.downloadBlobUrl dari JavaScript halaman.");
            return;
        }
        bridge.io.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(urlText).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                int status = conn.getResponseCode();
                if (status >= 400) {
                    cb.err("http_failed", "Unduhan gagal, status " + status);
                    return;
                }
                byte[] bytes;
                try (InputStream in = conn.getInputStream()) {
                    bytes = BridgeUtil.readAll(in, 100L * 1024 * 1024);
                }
                String mime = a.s("mime", conn.getContentType());
                cb.ok(saveBytes(name, mime, bytes, a.s("directory", "downloads")));
            } catch (Exception e) {
                cb.err("http_failed", BridgeUtil.errMessage(e));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void downloadDataUri(BridgeUtil.Args a, ProBridge.Cb cb) {
        String dataUri = a.s("dataUri", 0, a.s("url", null));
        if (dataUri == null || !dataUri.startsWith("data:")) {
            cb.err("invalid_arguments", "dataUri harus diawali data:.");
            return;
        }
        bridge.io.execute(() -> {
            try {
                int comma = dataUri.indexOf(',');
                if (comma < 0) throw new IllegalArgumentException("data URI tidak valid");
                String meta = dataUri.substring(5, comma);
                String data = dataUri.substring(comma + 1);
                String mime = a.s("mime", null);
                boolean isBase64 = meta.endsWith(";base64");
                if (mime == null) {
                    String metaMime = isBase64
                            ? meta.substring(0, meta.length() - 7) : meta;
                    mime = metaMime.isEmpty() ? "text/plain" : metaMime;
                }
                byte[] bytes = isBase64 ? BridgeUtil.unb64(data)
                        : BridgeUtil.utf8(java.net.URLDecoder.decode(data, "UTF-8"));
                String name = a.s("name", 1, null);
                if (name == null) {
                    name = "download-" + System.currentTimeMillis() + "."
                            + BridgeUtil.extOf(mime, "bin");
                }
                cb.ok(saveBytes(name, mime, bytes, a.s("directory", "downloads")));
            } catch (Exception e) {
                cb.err("native_error", BridgeUtil.errMessage(e));
            }
        });
    }
}
