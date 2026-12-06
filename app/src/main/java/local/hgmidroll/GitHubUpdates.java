package local.hgmidroll;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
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
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;

final class GitHubUpdates {
    private static final String API =
            "https://api.github.com/repos/LeonardoNorskog/hongguo-assistant/releases";
    private static final String KEY_ALIAS = "hongguo_github_update_token";
    private static final String TOKEN_PREF = "token";
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}");
    private static final Pattern TOKEN = Pattern.compile("github_pat_[A-Za-z0-9_]+");
    private static final String APK_PREFIX = "HongguoAssistant-";
    private static final long MAX_APK_BYTES = 64L * 1024 * 1024;

    static final class Release {
        final String version;
        final long assetId;
        final String digest;
        final long size;
        final String notes;

        Release(String version, long assetId, String digest, long size, String notes) {
            this.version = version;
            this.assetId = assetId;
            this.digest = digest;
            this.size = size;
            this.notes = notes;
        }
    }

    static final class UpdateException extends IOException {
        UpdateException(String message) {
            super(message);
        }
    }

    private final Context context;
    private final SharedPreferences preferences;

    GitHubUpdates(Context context) {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences("github_updates", Context.MODE_PRIVATE);
    }

    boolean hasToken() {
        return preferences.contains(TOKEN_PREF);
    }

    static boolean isFineGrainedToken(String token) {
        return TOKEN.matcher(token).matches();
    }

    void saveToken(String token) throws GeneralSecurityException, IOException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        String iv = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP);
        String encrypted = Base64.encodeToString(
                cipher.doFinal(token.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        if (!preferences.edit().putString(TOKEN_PREF, iv + "." + encrypted).commit()) {
            throw new UpdateException("保存 GitHub 授权失败。请重试。");
        }
    }

    void clearToken() throws IOException {
        if (!preferences.edit().remove(TOKEN_PREF).commit()) {
            throw new UpdateException("清除 GitHub 授权失败。请重试。");
        }
    }

    String readToken() throws UpdateException {
        try {
            String stored = preferences.getString(TOKEN_PREF, "");
            String[] parts = stored.split("\\.", -1);
            if (parts.length != 2) {
                throw new GeneralSecurityException();
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(false),
                    new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                    StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IOException | IllegalArgumentException error) {
            throw new UpdateException("请重新配置 GitHub 授权。");
        }
    }

    private static SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.getKey(KEY_ALIAS, null) instanceof SecretKey existing) {
            return existing;
        }
        if (!create) {
            throw new GeneralSecurityException();
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }

    Release check(String token) throws IOException, JSONException {
        HttpsURLConnection request = connect(new URL(API + "/latest"), token, "application/vnd.github+json");
        try {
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
                return parseLatest(new JSONObject(new String(response.toByteArray(), StandardCharsets.UTF_8)),
                        BuildConfig.VERSION_NAME);
            }
        } finally {
            request.disconnect();
        }
    }

    static Release parseLatest(JSONObject json, String installedVersion) throws JSONException, UpdateException {
        String tag = json.getString("tag_name");
        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        if (!VERSION.matcher(version).matches()) {
            throw new UpdateException("GitHub 发布的版本号格式不受支持。");
        }
        if (compareVersions(version, installedVersion) <= 0) {
            return null;
        }
        JSONArray assets = json.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (!apkName(version).equals(asset.getString("name"))) {
                continue;
            }
            long id = asset.getLong("id");
            long size = asset.getLong("size");
            String digest = asset.optString("digest");
            if (id <= 0 || size <= 0 || size > MAX_APK_BYTES || !digest.matches("sha256:[a-f0-9]{64}")) {
                break;
            }
            String notes = json.optString("body", "").trim();
            if (notes.length() > 1000) {
                notes = notes.substring(0, 1000) + "…";
            }
            return new Release(version, id, digest.substring(7), size, notes);
        }
        throw new UpdateException("新版发布缺少可校验的助手安装包。");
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

    File download(Release release) throws IOException, GeneralSecurityException, PackageManager.NameNotFoundException {
        File directory = new File(context.getCacheDir(), "updates");
        Files.createDirectories(directory.toPath());
        File staging = File.createTempFile("pending-update-", ".apk", context.getCacheDir());
        try {
            copyAsset(release, readToken(), staging);
            verifyPackage(staging, release.version);
            File apk = new File(directory, apkName(release.version));
            Files.move(staging.toPath(), apk.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return apk;
        } finally {
            Files.deleteIfExists(staging.toPath());
        }
    }

    private static void copyAsset(Release release, String token, File staging)
            throws IOException, GeneralSecurityException {
        HttpsURLConnection request = connect(new URL(API + "/assets/" + release.assetId),
                token, "application/octet-stream");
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
                request = connect(target, null, "application/octet-stream");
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
            throw new UpdateException("安装包与已安装的助手签名不同。");
        }
    }

    private static HttpsURLConnection connect(URL url, String token, String accept) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("Accept", accept);
        if (token != null) {
            connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
            connection.setRequestProperty("Authorization", "Bearer " + token);
        }
        return connection;
    }

    private static void requireSuccess(HttpsURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        if (status == 200) return;
        if (status == 429 || (status == 403 && "0".equals(connection.getHeaderField("X-RateLimit-Remaining")))) {
            throw new UpdateException("GitHub 请求次数达到上限。请稍后再试。");
        }
        if (status == 401 || status == 403 || status == 404) {
            throw new UpdateException("无法访问私有发布。请检查令牌有效期和该仓库的 Contents 读取权限。");
        }
        throw new UpdateException("GitHub 请求失败（" + status + "）。请稍后再试。");
    }
}
