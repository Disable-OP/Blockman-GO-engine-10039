#include "MapManager.h"
#include <fstream>
#include <algorithm>
#include <string>
#include "cpr/cpr.h"
#include "Resource/ZipArchive.h"
#include "libzippp.h"
#include "Util/ChecksumUtil.h"
#include "Util/Concurrent/WorkerThread.h"

#define RETURN_ON_FAIL(expr, msg, ...) if (!(expr)) { LordLogError(msg, ##__VA_ARGS__); return false; }
#define REJECT_PROMISE_ON_FAIL(expr, promise, msg, ...) if (!(expr)) { (promise).reject(StringUtil::Format(msg, ##__VA_ARGS__)); return false; }

namespace
{
    // Reject absolute paths, drive prefixes, NULs, and parent traversal before
    // extracting any map archive from an untrusted URL.
    bool normalizeSafeArchiveEntry(const std::string& rawName, std::string& normalized)
    {
        if (rawName.empty() || rawName.find('\0') != std::string::npos)
        {
            return false;
        }

        normalized = rawName;
        std::replace(normalized.begin(), normalized.end(), '\\', '/');
        if (normalized.empty() || normalized[0] == '/' ||
            normalized.find(':') != std::string::npos)
        {
            return false;
        }

        size_t start = 0;
        while (start < normalized.size())
        {
            const size_t end = normalized.find('/', start);
            const size_t length = (end == std::string::npos ? normalized.size() : end) - start;
            const std::string segment = normalized.substr(start, length);
            if (segment == "." || segment == "..")
            {
                return false;
            }
            if (end == std::string::npos)
            {
                break;
            }
            start = end + 1;
        }
        return true;
    }

    bool extractMapArchiveSafely(const String& zipPath, const String& mapPath)
    {
        libzippp::ZipArchive archive(zipPath.c_str());
        if (!archive.open())
        {
            LordLogError("Unable to open map ZIP: %s", zipPath.c_str());
            return false;
        }

        if (!PathUtil::IsDirExist(mapPath) && !PathUtil::CreateDir(mapPath))
        {
            archive.close();
            LordLogError("Unable to create map extraction directory: %s", mapPath.c_str());
            return false;
        }

        bool success = true;
        for (const auto& entry : archive.getEntries())
        {
            const std::string rawName = entry.getName();
            std::string normalizedName;
            if (!normalizeSafeArchiveEntry(rawName, normalizedName))
            {
                LordLogError("Rejecting unsafe map ZIP entry: %s", rawName.c_str());
                success = false;
                break;
            }

            String destination = PathUtil::ConcatPath(mapPath, normalizedName.c_str());
            if (entry.isDirectory())
            {
                if (!PathUtil::IsDirExist(destination) && !PathUtil::CreateDir(destination))
                {
                    LordLogError("Unable to create map ZIP directory: %s", destination.c_str());
                    success = false;
                    break;
                }
                continue;
            }

            const size_t separator = normalizedName.find_last_of('/');
            if (separator != std::string::npos)
            {
                const std::string parentName = normalizedName.substr(0, separator);
                String parentPath = PathUtil::ConcatPath(mapPath, parentName.c_str());
                if (!PathUtil::IsDirExist(parentPath) && !PathUtil::CreateDir(parentPath))
                {
                    LordLogError("Unable to create parent directory for map file: %s", parentPath.c_str());
                    success = false;
                    break;
                }
            }

            std::ofstream output(destination.c_str(), std::ios::binary | std::ios::trunc);
            if (!output)
            {
                LordLogError("Unable to write extracted map file: %s", destination.c_str());
                success = false;
                break;
            }
            entry.readContent(output);
            output.flush();
            if (!output)
            {
                LordLogError("Failed while writing extracted map file: %s", destination.c_str());
                success = false;
                break;
            }
        }

        archive.close();
        if (!success)
        {
            PathUtil::DelPath(mapPath);
        }
        return success;
    }

    bool readExactTextFile(const String& path, std::string& value)
    {
        std::ifstream input(path.c_str(), std::ios::binary);
        if (!input.good())
        {
            return false;
        }
        value.assign(std::istreambuf_iterator<char>(input), std::istreambuf_iterator<char>());
        while (!value.empty() && (value[value.size() - 1] == '\n' || value[value.size() - 1] == '\r'))
        {
            value.erase(value.size() - 1);
        }
        return true;
    }

    bool writeExactTextFile(const String& path, const std::string& value)
    {
        std::ofstream output(path.c_str(), std::ios::binary | std::ios::trunc);
        if (!output)
        {
            return false;
        }
        output.write(value.data(), static_cast<std::streamsize>(value.size()));
        output.flush();
        return static_cast<bool>(output);
    }
}

namespace GameClient
{

	const char* MapManager::DOWNLOAD_ADDRESS = "http://cloudatlasoft.u.qiniudn.com/";

	bool MapManager::mapExistsAndValid(const String & mapName, const std::string& mapNameReal, const String& mapUrl)
	{
		String mapRootPath = getMapRootPath();
		if (!PathUtil::IsDirExist(mapRootPath))
		{
			LordLogWarning("Map cache root is missing: %s", mapRootPath.c_str());
			return false;
		}

		String mapIdPath = getMapPath(mapName);
		if (!PathUtil::IsDirExist(mapIdPath))
		{
			return false;
		}

		String mapTempZipPath = PathUtil::ConcatPath(mapIdPath, (mapNameReal + "_temp.zip").c_str());
		if (PathUtil::IsFileExist(mapTempZipPath))
		{
			// A partial download is handled by downloadMapImpl, never by cache validation.
			return false;
		}

		String mapZipPath = PathUtil::ConcatPath(mapIdPath, (mapNameReal + ".zip").c_str());
		if (!PathUtil::IsFileExist(mapZipPath))
		{
			return false;
		}

		String sourceUrlPath = PathUtil::ConcatPath(mapIdPath, (mapNameReal + ".source-url").c_str());
		std::string cachedUrl;
		if (!readExactTextFile(sourceUrlPath, cachedUrl) || cachedUrl != std::string(mapUrl.c_str()))
		{
			LordLogInfo("Map cache URL changed or has no provenance marker; redownloading %s", mapNameReal.c_str());
			return false;
		}

		String mapPath = PathUtil::ConcatPath(mapIdPath, mapNameReal.c_str());
		if (PathUtil::IsDirExist(mapPath) && checkMd5(mapPath))
		{
			return true;
		}

		// The extracted tree is missing/corrupt, but the verified source ZIP still exists.
		if (PathUtil::IsDirExist(mapPath))
		{
			PathUtil::DelPath(mapPath);
		}
		if (!extractMapArchiveSafely(mapZipPath, mapPath))
		{
			PathUtil::DelPath(mapZipPath);
			return false;
		}
		if (!checkMd5(mapPath))
		{
			LordLogError("Cached map failed checksum validation after extraction: %s", mapNameReal.c_str());
			PathUtil::DelPath(mapPath);
			PathUtil::DelPath(mapZipPath);
			PathUtil::DelPath(sourceUrlPath);
			return false;
		}
		return true;
	}

	bool MapManager::checkMd5(const String & mapPath)
	{
		String checksumPath = PathUtil::ConcatPath(mapPath, "checksums.md5");
		RETURN_ON_FAIL(PathUtil::IsFileExist(checksumPath), "checksums.md5 is missing in the map %s", mapPath.c_str());
		RETURN_ON_FAIL(BLOCKMAN::ChecksumUtil::verify(checksumPath), "map %s failed the checksum verification", mapPath.c_str());
		StringArray fileList;
		PathUtil::EnumFilesInDir(fileList, mapPath, false, true);
		RETURN_ON_FAIL(fileList.size() == BLOCKMAN::ChecksumUtil::getEntryCount(checksumPath) + 1, "number of files in map %s is incorrect", mapPath.c_str());

		return true;
	}

	void MapManager::delelteMap(const String & mapName, const String & mapUrl)
	{
		// parse mapNameReal from mapUrl
		std::string mapUrlStr(mapUrl.c_str());
		std::string mapNameReal("");

		if (mapUrlStr.find_last_of("/") != mapUrlStr.npos)
		{
			mapNameReal = mapUrlStr.substr(mapUrlStr.find_last_of("/") + 1);
		}

		if (mapNameReal.find(".zip") != mapNameReal.npos)
		{
			mapNameReal = mapNameReal.substr(0, mapNameReal.find(".zip"));
		}

		String mapIdPath = getMapPath(mapName);
		String mapPath = PathUtil::ConcatPath(mapIdPath, mapNameReal.c_str());
		if (PathUtil::IsDirExist(mapPath))
		{
			PathUtil::DelPath(mapPath);
		}
	}

	MapManager::HttpPromise MapManager::downloadMap(const String & mapName, const String& mapUrl, const std::string& mapNameReal)
	{
		HttpPromise p;
		BLOCKMAN::WorkerThread::getDefault().addTask(&MapManager::downloadMapImpl, this, mapName, mapUrl, mapNameReal, p);
		return p;
	}

	bool MapManager::downloadMapImpl(const String & mapName, const String& mapUrl, const std::string& mapNameReal, HttpPromise promise)
	{
		// create root dir
		String mapRootPath = getMapRootPath();
		if (!PathUtil::IsDirExist(mapRootPath))
		{
			LordLogWarning("Map root path does not exists, create one");
			REJECT_PROMISE_ON_FAIL(PathUtil::CreateDir(mapRootPath), promise, "failed to create map root path");
		}

		// create mapNameId dir
		String mapIdPath = getMapPath(mapName);
		if (!PathUtil::IsDirExist(mapIdPath))
		{
			LordLogWarning("MapId path does not exists, create one");
			REJECT_PROMISE_ON_FAIL(PathUtil::CreateDir(mapIdPath), promise, "failed to create mapid path");
		}

		// temp.zip is whether exist.
		String mapTempZipPath = PathUtil::ConcatPath(mapIdPath, (mapNameReal + "_temp.zip").c_str());

		cpr::Response res;
		// broken-point continuingly-transferring.
		// Range identify the range of the file that need to request
		if (PathUtil::IsFileExist(mapTempZipPath))
		{
			std::ifstream isTemp(mapTempZipPath.c_str(), std::ios::binary | std::ios::ate);
			auto range_size = isTemp.tellg();

			char range_buf[128];
			sprintf(range_buf, "bytes=%d-", (unsigned int)range_size);
			std::string strRange(range_buf);

			res = cpr::Get(
				cpr::Url(mapUrl.c_str()),
				cpr::ConnectTimeout(std::chrono::seconds(10)),
				cpr::Timeout(180000),
				cpr::Header{ { "Range", strRange } },
				cpr::XferInfo([promise](const cpr::TransferProgress& progress2) mutable -> int
			{
				if (progress2.downloadTotal == 0)
				{
					promise.progress(0.0, 0.0);
				}
				else
				{
					promise.progress(static_cast<double>(progress2.downloadNow) / progress2.downloadTotal, static_cast<float>(progress2.downloadTotal));
				}
				return 0;
			}));
		}
		// download all file
		else
		{
			// delete all files in mapNameId dir.
			PathUtil::DelFilesInDir(mapIdPath);

			res = cpr::Get(
				cpr::Url(mapUrl.c_str()),
				cpr::ConnectTimeout(std::chrono::seconds(10)),
				cpr::Timeout(180000),
				cpr::XferInfo([promise](const cpr::TransferProgress& progress2) mutable -> int
			{
				if (progress2.downloadTotal == 0)
				{
					promise.progress(0.0, 0.0);
				}
				else
				{
					promise.progress(static_cast<double>(progress2.downloadNow) / progress2.downloadTotal, static_cast<float>(progress2.downloadTotal));
				}
				return 0;
			}));
		}

		REJECT_PROMISE_ON_FAIL(res.status_code >= 200 && res.status_code < 300, promise,
			"Failed to download the map %s. HTTP status code: %d", mapName.c_str(), res.status_code);

		std::ofstream os(mapTempZipPath.c_str(), std::ios::binary | std::ios::app);
		os.write(res.text.data(), res.text.size());
		os.flush();
		os.close();
		if (!os)
		{
			promise.reject(StringUtil::Format("failed to write downloaded map to file: %s", mapTempZipPath.c_str()));
			PathUtil::DelPath(mapTempZipPath);
			return false;
		}

		REJECT_PROMISE_ON_FAIL(!res.error, promise, "Error occured while downloading the map %s: code: %d, msg: %s",
			mapName.c_str(), static_cast<int>(res.error.code), res.error.message.c_str());

		// rename temp.zip to map.zip
		String mapZipPath = PathUtil::ConcatPath(mapIdPath, (mapNameReal + ".zip").c_str());
		PathUtil::RenameFile(mapTempZipPath, mapZipPath);

		// create map dir
		String mapPath = PathUtil::ConcatPath(mapIdPath, mapNameReal.c_str());
		REJECT_PROMISE_ON_FAIL(PathUtil::CreateDir(mapPath), promise, "failed to create map path %s", mapPath.c_str());

		// unzip map
		libzippp::ZipArchive archive(mapZipPath.c_str());
		if (!archive.open())
		{
			promise.reject(StringUtil::Format("failed to open zip file: %s", mapZipPath.c_str()));
			PathUtil::DelPath(mapZipPath);
			return false;
		}
		for (const auto& entry : archive.getEntries())
		{
			auto filePath = PathUtil::ConcatPath(mapPath, entry.getName().c_str());
			if (entry.isDirectory())
			{
				if (!PathUtil::IsDirExist(filePath.c_str())) {
					PathUtil::CreateDir(filePath.c_str());
				}
			}
			else
			{
				std::ofstream os(filePath.c_str(), std::ios::binary | std::ios::trunc);
				entry.readContent(os);
			}
		}
		archive.close();

		// check md5
		REJECT_PROMISE_ON_FAIL(checkMd5(mapPath), promise, "downloadMapImpl checksums.md5 error : %s", mapNameReal.c_str());
		promise.fulfill();
		return true;
	}
}
