package local.chelaile.cleanui;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

final class GitHubUpdates {
    private static final String REPOSITORY_PATH = "LeonardoNorskog/xposed-modules";
    static final String REPOSITORY = "https://github.com/" + REPOSITORY_PATH;
    static final String RELEASES = REPOSITORY + "/releases";
    private static final String MANIFEST_PATH = "/updates/chelaile-cleanui.json";
    private static final String MANIFEST = "https://raw.githubusercontent.com/" + REPOSITORY_PATH
            + "/main" + MANIFEST_PATH;
    private static final String MIRROR_MANIFEST = "https://cdn.jsdelivr.net/gh/" + REPOSITORY_PATH
            + "@main" + MANIFEST_PATH;
    private static final String DOWNLOAD = REPOSITORY + "/releases/download/chelaile-cleanui-v";
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}");
    private static final String APK_PREFIX = "chelaile-cleanui-";
    private static final int CHECK_TIMEOUT_MS = 6000;
    private static final long MAX_APK_BYTES = 64L * 1024 * 1024;

    static final class Release {
        final String version;
        final String digest;
        final long size;
        final String notes;

        Release(String version, String digest, long size, String notes) {
            this.version = version;
            this.digest = digest;
            this.size = size;
            this.notes = notes;
        }
    }

    static final class CheckResult {
        final Release release;
        final boolean fromMirror;

        CheckResult(Release release, boolean fromMirror) {
            this.release = release;
            this.fromMirror = fromMirror;
        }
    }

    static final class UpdateException extends IOException {
        UpdateException(String message) {
            super(message);
        }
    }

    static final class NoReleaseException extends IOException {
        NoReleaseException(String message) {
            super(message);
        }
    }

    private final Context context;

    GitHubUpdates(Context context) {
        this.context = context.getApplicationContext();
    }

    CheckResult check() throws IOException, JSONException {
        try {
            return new CheckResult(checkManifest(MANIFEST), false);
        } catch (IOException | JSONException primaryFailure) {
            try {
                return new CheckResult(checkManifest(MIRROR_MANIFEST), true);
            } catch (IOException | JSONException mirrorFailure) {
                primaryFailure.addSuppressed(mirrorFailure);
                throw primaryFailure;
            }
        }
    }

    private Release checkManifest(String address) throws IOException, JSONException {
        HttpsURLConnection request = connect(new URL(address), "application/json");
        request.setConnectTimeout(CHECK_TIMEOUT_MS);
        request.setReadTimeout(CHECK_TIMEOUT_MS);
        request.setUseCaches(false);
        request.setRequestProperty("Cache-Control", "no-cache");
        try {
            if (request.getResponseCode() == HttpsURLConnection.HTTP_NOT_FOUND) {
                throw new NoReleaseException(context.getString(R.string.update_no_release,
                        context.getString(R.string.app_name)));
            }
            requireSuccess(request);
            try (InputStream input = request.getInputStream();
                 ByteArrayOutputStream response = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (response.size() + count > 512 * 1024) {
                        throw new UpdateException("GitHub 发布信息过大。");
                    }
                    response.write(buffer, 0, count);
                }
                return parseManifest(new JSONObject(new String(response.toByteArray(), StandardCharsets.UTF_8)),
                        BuildConfig.VERSION_NAME);
            }
        } finally {
            request.disconnect();
        }
    }

    static Release parseManifest(JSONObject json, String installedVersion) throws JSONException, UpdateException {
        String version = json.getString("version");
        if (!VERSION.matcher(version).matches()) {
            throw new UpdateException("GitHub 发布的版本号格式不受支持。");
        }
        if (compareVersions(version, installedVersion) <= 0) {
            return null;
        }
        long size = json.getLong("size");
        String digest = json.getString("sha256");
        if (size <= 0 || size > MAX_APK_BYTES || !digest.matches("[a-f0-9]{64}")) {
            throw new UpdateException("新版发布缺少可校验的模块安装包。");
        }
        String notes = json.optString("notes", "").trim();
        if (notes.length() > 1000) {
            notes = notes.substring(0, 1000) + "…";
        }
        return new Release(version, digest, size, notes);
    }

    private static int compareVersions(String a, String b) {
        String[] first = a.split("\\.");
        String[] second = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int comparison = Integer.compare(Integer.parseInt(first[i]), Integer.parseInt(second[i]));
            if (comparison != 0) return comparison;
        }
        return 0;
    }

    private static String apkName(String version) {
        return APK_PREFIX + version + ".apk";
    }

    static boolean isApkName(String name) {
        return name != null && name.startsWith(APK_PREFIX) && name.endsWith(".apk")
                && VERSION.matcher(name.substring(APK_PREFIX.length(), name.length() - 4)).matches();
    }

    static File cacheDirectory(Context context) {
        return new File(context.getCacheDir(), "updates");
    }

    static String downloadAddress(Release release) {
        return DOWNLOAD + release.version + "/" + apkName(release.version);
    }

    File download(Release release) throws IOException, GeneralSecurityException, PackageManager.NameNotFoundException {
        File directory = cacheDirectory(context);
        Files.createDirectories(directory.toPath());
        File staging = File.createTempFile("pending-update-", ".apk", context.getCacheDir());
        try {
            copyAsset(new URL(downloadAddress(release)), release, staging);
            verifyPackage(staging, release.version);
            File apk = new File(directory, apkName(release.version));
            Files.move(staging.toPath(), apk.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return apk;
        } finally {
            Files.deleteIfExists(staging.toPath());
        }
    }

    private static void copyAsset(URL asset, Release release, File staging)
            throws IOException, GeneralSecurityException {
        HttpsURLConnection request = connect(asset, "application/octet-stream");
        try {
            if (request.getResponseCode() == HttpsURLConnection.HTTP_MOVED_TEMP) {
                String location = request.getHeaderField("Location");
                if (location == null) throw new UpdateException("GitHub 未返回安装包下载地址。");
                URL target = new URL(location);
                if (!"https".equals(target.getProtocol()) || target.getUserInfo() != null
                        || !target.getHost().endsWith(".githubusercontent.com")) {
                    throw new UpdateException("GitHub 安装包下载地址不受支持。");
                }
                request.disconnect();
                request = connect(target, "application/octet-stream");
            }
            requireSuccess(request);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long size = 0;
            try (InputStream input = request.getInputStream();
                 FileOutputStream output = new FileOutputStream(staging)) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    size += count;
                    if (size > release.size) {
                        throw new UpdateException("安装包大小与发布记录不一致。");
                    }
                    digest.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                }
            }
            StringBuilder hash = new StringBuilder(64);
            for (byte value : digest.digest()) {
                hash.append(Character.forDigit((value >>> 4) & 15, 16));
                hash.append(Character.forDigit(value & 15, 16));
            }
            if (size != release.size || !release.digest.contentEquals(hash)) {
                throw new UpdateException("安装包校验失败。请重新下载。");
            }
        } finally {
            request.disconnect();
        }
    }

    @SuppressWarnings("deprecation")
    private void verifyPackage(File apk, String version)
            throws UpdateException, PackageManager.NameNotFoundException {
        PackageManager pm = context.getPackageManager();
        PackageInfo installed = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        // Android 10 requires GET_SIGNATURES to collect the certificates of an APK archive.
        int archiveFlags = PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES;
        PackageInfo update = pm.getPackageArchiveInfo(apk.getPath(), archiveFlags);
        if (update == null || !installed.packageName.equals(update.packageName)
                || !version.equals(update.versionName)
                || update.getLongVersionCode() <= installed.getLongVersionCode()) {
            throw new UpdateException("安装包的应用或版本与更新不匹配。");
        }
        if (installed.signingInfo == null || update.signingInfo == null
                || !Arrays.equals(installed.signingInfo.getApkContentsSigners(),
                        update.signingInfo.getApkContentsSigners())) {
            throw new UpdateException("安装包与已安装的模块签名不同。");
        }
    }

    private static HttpsURLConnection connect(URL url, String accept) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("Accept", accept);
        return connection;
    }

    private static void requireSuccess(HttpsURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status == 200) return;
        if (status == 404) {
            throw new UpdateException("GitHub 上的更新文件暂不可用。请稍后再试。");
        }
        throw new UpdateException("GitHub 请求失败（" + status + "）。请稍后再试。");
    }
}
