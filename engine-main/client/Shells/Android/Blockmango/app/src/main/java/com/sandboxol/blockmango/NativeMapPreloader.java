package com.sandboxol.blockmango;

import android.net.Uri;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Stages a native Blockman map archive before the local authoritative server starts.
 *
 * The C++ map loader remains the checksum authority. This preloader's duties are to
 * avoid starting the server against a missing map folder, prevent unsafe ZIP paths,
 * create the same client-cache markers the native MapManager expects, and stage the
 * extracted folder beneath the resource root so Server::init sees it as its mapDir.
 *
 * A script/resource package without native region data is not transformed into a
 * world here; the result records whether Anvil region files were actually present.
 */
public final class NativeMapPreloader {
    private static final String TAG = "NativeMapPreloader";
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final long MAX_ARCHIVE_BYTES = 768L * 1024L * 1024L;
    private static final long MAX_EXPANDED_BYTES = 1536L * 1024L * 1024L;
    private static final long MAX_ENTRY_BYTES = 512L * 1024L * 1024L;
    private static final int BUFFER_SIZE = 64 * 1024;

    private NativeMapPreloader() {}

    public static Result prepareAndStage(String mapRootPath, String resourceRootPath,
                                         String gameType, String rawUrl) throws IOException {
        if (gameType == null || !gameType.matches("g[0-9]{3,5}")) {
            throw new IOException("The map loader requires a valid game ID such as g1046.");
        }
        String validationError = MapUrlStore.validate(rawUrl);
        if (validationError != null) {
            throw new IOException(validationError);
        }

        final String url = rawUrl.trim();
        final String baseName = archiveBaseName(url);
        final File mapRoot = ensureDirectory(new File(mapRootPath), "map cache root");
        final File resourceRoot = ensureDirectory(new File(resourceRootPath), "engine resource root");
        final File mapIdDirectory = ensureDirectory(new File(mapRoot, gameType), "map ID directory");
        final File archiveFile = new File(mapIdDirectory, baseName + ".zip");
        final File partialFile = new File(mapIdDirectory, baseName + "_temp.zip");
        final File partialUrlFile = new File(mapIdDirectory, baseName + "_temp.url");
        final File sourceUrlFile = new File(mapIdDirectory, baseName + ".source-url");
        final File extractedDirectory = new File(mapIdDirectory, baseName);
        final File serverStageDirectory = new File(resourceRoot, gameType);
        final File serverStageUrlFile = new File(resourceRoot, ".native-map-stage-" + gameType + ".source-url");

        boolean cacheUsable = archiveFile.isFile() && extractedDirectory.isDirectory()
                && new File(extractedDirectory, "checksums.md5").isFile()
                && url.equals(readText(sourceUrlFile));

        if (cacheUsable) {
            try {
                // A previous app crash, disk-full event, or manual file edit may
                // have left corrupt extracted files under a valid URL marker.
                // Do not stage those bytes into the authoritative server world.
                verifyNativeChecksums(extractedDirectory);
            } catch (IOException invalidCache) {
                Log.w(TAG, "Discarding cached map with failed checksums: " + invalidCache.getMessage());
                cacheUsable = false;
            }
        }

        if (!cacheUsable) {
            deleteTree(partialFile);
            deleteTree(partialUrlFile);
            deleteTree(archiveFile);
            deleteTree(sourceUrlFile);
            deleteTree(extractedDirectory);

            writeText(partialUrlFile, url);
            downloadArchive(url, partialFile);
            if (!partialFile.renameTo(archiveFile)) {
                copyFile(partialFile, archiveFile);
                deleteTree(partialFile);
            }
            extractSafely(archiveFile, extractedDirectory);
            File checksum = new File(extractedDirectory, "checksums.md5");
            if (!checksum.isFile() || checksum.length() == 0L) {
                deleteTree(extractedDirectory);
                throw new IOException("The downloaded ZIP does not contain a root checksums.md5. It is not a valid native map archive.");
            }
            verifyNativeChecksums(extractedDirectory);
            writeText(sourceUrlFile, url);
            deleteTree(partialUrlFile);
        }

        // Do not repeatedly copy a large map into the server's authoritative mapDir.
        // The marker is written only after every extracted file has been copied.
        if (!url.equals(readText(serverStageUrlFile)) || !serverStageDirectory.isDirectory()) {
            deleteTree(serverStageDirectory);
            copyTree(extractedDirectory, serverStageDirectory);
            writeText(serverStageUrlFile, url);
        }

        // The archive may use the common nested "region/" layout, while this
        // engine fork's AnvilManager reads r.x.z.mca at the map-root itself.
        // Normalize only the server staging copy; keep the validated client-cache
        // archive and manifest byte-for-byte unchanged.
        int regionCount = normalizeServerRegionLayout(serverStageDirectory);
        Log.i(TAG, "Staged map " + gameType + "/" + baseName + " for native server; root region files=" + regionCount);
        return new Result(gameType, baseName, url, extractedDirectory.getAbsolutePath(),
                serverStageDirectory.getAbsolutePath(), regionCount);
    }

    private static String archiveBaseName(String rawUrl) throws IOException {
        final Uri uri;
        try {
            uri = Uri.parse(rawUrl);
        } catch (RuntimeException error) {
            throw new IOException("The map URL could not be parsed.");
        }
        String fileName = uri.getLastPathSegment();
        if (fileName == null || !fileName.toLowerCase(Locale.US).endsWith(".zip")) {
            throw new IOException("The native map URL must end in a .zip path.");
        }
        String base = fileName.substring(0, fileName.length() - 4);
        if (base.length() == 0 || ".".equals(base) || "..".equals(base)
                || !base.matches("[A-Za-z0-9._-]{1,128}")) {
            throw new IOException("The map archive filename contains unsupported characters.");
        }
        return base;
    }

    private static File ensureDirectory(File directory, String purpose) throws IOException {
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Could not create " + purpose + ": " + directory.getAbsolutePath());
        }
        if (!directory.isDirectory()) {
            throw new IOException("The " + purpose + " path is not a directory: " + directory.getAbsolutePath());
        }
        return directory.getCanonicalFile();
    }

    private static void downloadArchive(String rawUrl, File destination) throws IOException {
        HttpURLConnection connection = null;
        InputStream input = null;
        OutputStream output = null;
        long totalBytes = 0L;
        try {
            URL requested = new URL(rawUrl);
            connection = (HttpURLConnection) requested.openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/zip, application/octet-stream;q=0.9, */*;q=0.1");
            connection.setRequestProperty("User-Agent", "BlockmanStandaloneMapLoader/1.0");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new IOException("Map server returned HTTP " + status + ".");
            }
            if ("https".equalsIgnoreCase(requested.getProtocol())
                    && !"https".equalsIgnoreCase(connection.getURL().getProtocol())) {
                throw new IOException("The map host redirected HTTPS to an insecure HTTP URL; download refused.");
            }
            long declaredLength = -1L;
            String contentLengthHeader = connection.getHeaderField("Content-Length");
            if (contentLengthHeader != null) {
                try { declaredLength = Long.parseLong(contentLengthHeader.trim()); }
                catch (NumberFormatException ignored) { declaredLength = -1L; }
            }
            if (declaredLength > MAX_ARCHIVE_BYTES) {
                throw new IOException("The map archive exceeds the 768 MiB safety limit.");
            }
            input = new BufferedInputStream(connection.getInputStream(), BUFFER_SIZE);
            output = new BufferedOutputStream(new FileOutputStream(destination, false), BUFFER_SIZE);
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = input.read(buffer)) != -1) {
                totalBytes += read;
                if (totalBytes > MAX_ARCHIVE_BYTES) {
                    throw new IOException("The map archive exceeded the 768 MiB safety limit while downloading.");
                }
                output.write(buffer, 0, read);
            }
            output.flush();
            if (totalBytes == 0L) throw new IOException("The map server returned an empty ZIP.");
            if (declaredLength >= 0L && declaredLength != totalBytes) {
                throw new IOException("The downloaded map size does not match the HTTP Content-Length.");
            }
        } catch (IOException error) {
            deleteTree(destination);
            throw error;
        } finally {
            closeQuietly(input);
            closeQuietly(output);
            if (connection != null) connection.disconnect();
        }
    }

    private static void extractSafely(File archiveFile, File destination) throws IOException {
        deleteTree(destination);
        if (!destination.mkdirs() && !destination.isDirectory()) {
            throw new IOException("Could not create map extraction directory.");
        }
        final String canonicalRoot = destination.getCanonicalPath() + File.separator;
        final Set<String> seenFiles = new HashSet<String>();
        long totalExpanded = 0L;
        ZipInputStream input = null;
        try {
            input = new ZipInputStream(new BufferedInputStream(new FileInputStream(archiveFile), BUFFER_SIZE));
            ZipEntry entry;
            byte[] buffer = new byte[BUFFER_SIZE];
            while ((entry = input.getNextEntry()) != null) {
                String relative = normalizeEntryName(entry.getName());
                if (relative.length() == 0) {
                    input.closeEntry();
                    continue;
                }
                File outputFile = new File(destination, relative);
                String canonicalOutput = outputFile.getCanonicalPath();
                if (!canonicalOutput.startsWith(canonicalRoot)) {
                    throw new IOException("The ZIP contains a path outside the map directory: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    if (!outputFile.exists() && !outputFile.mkdirs() && !outputFile.isDirectory()) {
                        throw new IOException("Could not create extracted map directory: " + relative);
                    }
                    input.closeEntry();
                    continue;
                }
                if (!seenFiles.add(relative)) {
                    throw new IOException("The ZIP contains a duplicate file path: " + relative);
                }

                File parent = outputFile.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
                    throw new IOException("Could not create parent directory for: " + relative);
                }
                OutputStream output = new BufferedOutputStream(new FileOutputStream(outputFile, false), BUFFER_SIZE);
                long entryBytes = 0L;
                try {
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        entryBytes += read;
                        totalExpanded += read;
                        if (entryBytes > MAX_ENTRY_BYTES || totalExpanded > MAX_EXPANDED_BYTES) {
                            throw new IOException("The map ZIP exceeds the expanded-file safety limits.");
                        }
                        output.write(buffer, 0, read);
                    }
                    output.flush();
                } finally {
                    closeQuietly(output);
                }
                input.closeEntry();
            }
        } catch (IOException error) {
            deleteTree(destination);
            throw error;
        } finally {
            closeQuietly(input);
        }
    }

    private static String normalizeEntryName(String original) throws IOException {
        if (original == null || original.indexOf('\0') >= 0) {
            throw new IOException("The ZIP contains an invalid entry name.");
        }
        String path = original.replace('\\', '/');
        if (path.startsWith("/") || path.startsWith("//")
                || path.matches("^[A-Za-z]:.*")) {
            throw new IOException("The ZIP contains an absolute entry path: " + original);
        }
        String[] segments = path.split("/");
        StringBuilder normalized = new StringBuilder();
        for (String segment : segments) {
            if (segment.length() == 0) continue;
            if (".".equals(segment) || "..".equals(segment)) {
                throw new IOException("The ZIP contains a parent-traversal path: " + original);
            }
            if (normalized.length() > 0) normalized.append('/');
            normalized.append(segment);
        }
        return normalized.toString();
    }

    /**
     * Mirrors the native ChecksumUtil contract before the server sees the files:
     * each non-manifest file must be named once with a 32-hex MD5 digest followed
     * by two separator characters and a relative path. The manifest itself is
     * excluded from its own digest list and from the expected entry count.
     */
    private static void verifyNativeChecksums(File root) throws IOException {
        File manifest = new File(root, "checksums.md5");
        if (!manifest.isFile()) throw new IOException("Native map checksum manifest is missing.");
        BufferedReader reader = null;
        Set<String> expectedFiles = new HashSet<String>();
        try {
            reader = new BufferedReader(new FileReader(manifest));
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.trim().length() == 0) continue;
                if (line.length() < 35) {
                    throw new IOException("Invalid checksums.md5 line " + lineNumber + ".");
                }
                String expected = line.substring(0, 32).toLowerCase(Locale.US);
                if (!expected.matches("[a-f0-9]{32}") ||
                        line.charAt(32) != ' ' || line.charAt(33) != ' ') {
                    throw new IOException("Invalid MD5 entry separator or digest on line " + lineNumber + ".");
                }
                String relative = normalizeEntryName(line.substring(34).trim()).replace('\\', '/');
                if (relative.length() == 0 || "checksums.md5".equals(relative) ||
                        !expectedFiles.add(relative)) {
                    throw new IOException("Invalid or duplicate checksum path on line " + lineNumber + ".");
                }

                File source = new File(root, relative);
                String canonicalRoot = root.getCanonicalPath() + File.separator;
                String canonicalSource = source.getCanonicalPath();
                if (!canonicalSource.startsWith(canonicalRoot) || !source.isFile()) {
                    throw new IOException("A checksummed map file is missing or unsafe: " + relative);
                }
                String actual = md5File(source);
                if (!expected.equals(actual)) {
                    throw new IOException("MD5 mismatch for native map file: " + relative);
                }
            }
        } finally {
            closeQuietly(reader);
        }
        int actualFiles = countAllFiles(root);
        if (expectedFiles.isEmpty() || actualFiles != expectedFiles.size() + 1) {
            throw new IOException("Native map archive file count does not match checksums.md5.");
        }
    }

    private static String md5File(File file) throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("MD5 digest provider is unavailable.");
        }
        InputStream input = null;
        try {
            input = new BufferedInputStream(new FileInputStream(file), BUFFER_SIZE);
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            byte[] bytes = digest.digest();
            StringBuilder output = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                output.append(String.format(Locale.US, "%02x", value & 0xff));
            }
            return output.toString();
        } finally {
            closeQuietly(input);
        }
    }

    private static int countAllFiles(File root) throws IOException {
        File[] children = root.listFiles();
        if (children == null) throw new IOException("Could not inspect extracted map files.");
        int count = 0;
        for (File child : children) {
            if (child.isDirectory()) count += countAllFiles(child);
            else if (child.isFile()) count++;
        }
        return count;
    }

    private static int normalizeServerRegionLayout(File mapDirectory) throws IOException {
        // This engine revision passes Root::getMapPath() directly into
        // AnvilManager; getAnvilFilePath() appends "r.<x>.<z>.mca" to that
        // exact directory. Some archives instead store those files under
        // region/. Copy them into the server's expected map root, without
        // changing the checksum-verified source tree.
        File nestedRegionDirectory = new File(mapDirectory, "region");
        if (nestedRegionDirectory.isDirectory()) {
            File[] nestedFiles = nestedRegionDirectory.listFiles();
            if (nestedFiles == null) throw new IOException("Could not inspect nested Anvil region directory.");
            for (File nested : nestedFiles) {
                if (!nested.isFile() || !nested.getName().matches("r\\.-?[0-9]+\\.-?[0-9]+\\.mca")) continue;
                File rootFile = new File(mapDirectory, nested.getName());
                if (rootFile.exists()) {
                    if (!md5File(rootFile).equals(md5File(nested))) {
                        throw new IOException("Conflicting root and nested region files share the name " + nested.getName());
                    }
                } else {
                    copyFile(nested, rootFile);
                }
            }
        }

        File[] children = mapDirectory.listFiles();
        if (children == null) throw new IOException("Could not inspect the staged map directory.");
        int count = 0;
        for (File child : children) {
            if (child.isFile() && child.getName().matches("r\\.-?[0-9]+\\.-?[0-9]+\\.mca")) {
                count++;
            }
        }
        return count;
    }

    private static void copyTree(File source, File destination) throws IOException {
        if (source == null || !source.isDirectory()) {
            throw new IOException("The extracted map directory is missing.");
        }
        if (!destination.exists() && !destination.mkdirs() && !destination.isDirectory()) {
            throw new IOException("Could not create server map directory: " + destination.getAbsolutePath());
        }
        File[] children = source.listFiles();
        if (children == null) throw new IOException("Could not list extracted map files.");
        for (File child : children) {
            File output = new File(destination, child.getName());
            if (child.isDirectory()) copyTree(child, output);
            else copyFile(child, output);
        }
    }

    private static void copyFile(File source, File destination) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("Could not create output parent: " + parent.getAbsolutePath());
        }
        InputStream input = null;
        OutputStream output = null;
        try {
            input = new BufferedInputStream(new FileInputStream(source), BUFFER_SIZE);
            output = new BufferedOutputStream(new FileOutputStream(destination, false), BUFFER_SIZE);
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            output.flush();
        } finally {
            closeQuietly(input);
            closeQuietly(output);
        }
    }

    private static String readText(File file) {
        if (file == null || !file.isFile()) return null;
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new FileReader(file));
            StringBuilder output = new StringBuilder();
            char[] chars = new char[2048];
            int count;
            while ((count = reader.read(chars)) != -1) output.append(chars, 0, count);
            return output.toString().trim();
        } catch (IOException error) {
            return null;
        } finally {
            closeQuietly(reader);
        }
    }

    private static void writeText(File file, String text) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("Could not create marker directory: " + parent.getAbsolutePath());
        }
        OutputStream output = null;
        try {
            output = new FileOutputStream(file, false);
            output.write(text.getBytes("UTF-8"));
            output.flush();
        } finally {
            closeQuietly(output);
        }
    }

    private static void deleteTree(File path) {
        if (path == null || !path.exists()) return;
        if (path.isDirectory()) {
            File[] children = path.listFiles();
            if (children != null) {
                for (File child : children) deleteTree(child);
            }
        }
        if (!path.delete()) Log.w(TAG, "Could not delete stale path: " + path.getAbsolutePath());
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) return;
        try { closeable.close(); } catch (IOException ignored) { }
    }

    public static final class Result {
        public final String gameType;
        public final String archiveBaseName;
        public final String url;
        public final String extractedDirectory;
        public final String serverStageDirectory;
        public final int anvilRegionFiles;

        Result(String gameType, String archiveBaseName, String url, String extractedDirectory,
               String serverStageDirectory, int anvilRegionFiles) {
            this.gameType = gameType;
            this.archiveBaseName = archiveBaseName;
            this.url = url;
            this.extractedDirectory = extractedDirectory;
            this.serverStageDirectory = serverStageDirectory;
            this.anvilRegionFiles = anvilRegionFiles;
        }

        public boolean hasAnvilRegionData() { return anvilRegionFiles > 0; }

        public String describeChunkSource() {
            if (anvilRegionFiles > 0) {
                return "Found " + anvilRegionFiles + " Anvil region file(s). The server can load saved regions and generate chunks absent from those regions.";
            }
            return "This archive contains no r.x.z.mca Anvil region files. The server will generate terrain for missing chunks; the ZIP may be a resource/script bundle rather than a static world.";
        }
    }
}
