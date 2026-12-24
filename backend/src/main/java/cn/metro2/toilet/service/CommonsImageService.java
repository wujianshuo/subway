package cn.metro2.toilet.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Wikimedia Commons 图片采集：只接受自由许可，自动记录作者与授权信息。
 * 不抓取小红书等受用户协议与版权限制的平台。
 */
@Service
public class CommonsImageService {
    private static final Logger log = LoggerFactory.getLogger(CommonsImageService.class);
    private static final List<String> FREE_MARKERS = Arrays.asList(
            "cc0", "ccby", "ccsa", "publicdomain", "pdself", "gfdl", "attribution", "ownwork");

    private final ObjectMapper mapper = new ObjectMapper();
    private final ToiletMediaService mediaService;
    private final String apiEndpoint;
    private final Proxy proxy;

    public CommonsImageService(ToiletMediaService mediaService,
                               @Value("${app.images.commons-api:https://commons.wikimedia.org/w/api.php}") String apiEndpoint,
                               @Value("${app.images.proxy-host:}") String proxyHost,
                               @Value("${app.images.proxy-port:0}") int proxyPort) {
        this.mediaService = mediaService;
        this.apiEndpoint = apiEndpoint == null || apiEndpoint.trim().isEmpty()
                ? "https://commons.wikimedia.org/w/api.php" : apiEndpoint.trim();
        if (proxyHost == null || proxyHost.trim().isEmpty()) {
            this.proxy = Proxy.NO_PROXY;
        } else {
            this.proxy = new Proxy(Proxy.Type.HTTP,
                    new InetSocketAddress(proxyHost.trim(), proxyPort <= 0 ? 7897 : proxyPort));
        }
    }

    /** 先按关键词检索；被限流或无结果时退回按分类名列举。 */
    public List<Map<String, Object>> search(String keyword) throws IOException {
        IOException lastError = null;
        try {
            List<Map<String, Object>> hits = searchByKeyword(keyword);
            if (!hits.isEmpty()) {
                return hits;
            }
        } catch (IOException ex) {
            lastError = ex;
            log.warn("Commons 关键词检索失败，改用分类浏览：{}", ex.getMessage());
        }
        try {
            return searchByCategory(keyword);
        } catch (IOException ex) {
            if (lastError != null) {
                throw new IOException(ex.getMessage() + "（关键词检索：" + lastError.getMessage() + "）");
            }
            throw ex;
        }
    }

    private List<Map<String, Object>> searchByKeyword(String keyword) throws IOException {
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("action", "query");
        params.put("format", "json");
        params.put("list", "search");
        params.put("srsearch", keyword == null ? "" : keyword);
        params.put("srnamespace", "6");
        params.put("srlimit", "12");
        JsonNode found = api(params).path("query").path("search");
        List<String> titles = new ArrayList<String>();
        for (JsonNode node : found) {
            titles.add(node.path("title").asText());
        }
        return details(titles);
    }

    /** 关键词形如 Category:Guangzhou South Railway Station 时走分类列举。 */
    private List<Map<String, Object>> searchByCategory(String keyword) throws IOException {
        String category = keyword != null && keyword.startsWith("Category:")
                ? keyword : "Category:" + keyword;
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("action", "query");
        params.put("format", "json");
        params.put("list", "categorymembers");
        params.put("cmtitle", category);
        params.put("cmtype", "file");
        params.put("cmlimit", "20");
        List<String> titles = new ArrayList<String>();
        for (JsonNode node : api(params).path("query").path("categorymembers")) {
            titles.add(node.path("title").asText());
        }
        if (titles.isEmpty()) {
            throw new IOException("分类 " + category + " 下没有图片文件。");
        }
        return details(titles);
    }

    private List<Map<String, Object>> details(List<String> titles) throws IOException {
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        if (titles.isEmpty()) {
            return items;
        }
        StringBuilder joined = new StringBuilder();
        for (String title : titles) {
            if (joined.length() > 0) {
                joined.append('|');
            }
            joined.append(title);
        }
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("action", "query");
        params.put("format", "json");
        params.put("prop", "imageinfo");
        params.put("iiprop", "url|extmetadata|mime|size");
        params.put("iiurlwidth", "1024");
        params.put("titles", joined.toString());
        JsonNode pages = api(params).path("query").path("pages");
        for (JsonNode page : pages) {
            JsonNode info = page.path("imageinfo").path(0);
            if (info.isMissingNode() || info.isNull()) {
                continue;
            }
            JsonNode meta = info.path("extmetadata");
            String license = clean(meta.path("LicenseShortName").path("value").asText(""));
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("title", page.path("title").asText());
            item.put("thumbUrl", info.path("thumburl").asText(info.path("url").asText("")));
            item.put("pageUrl", info.path("descriptionurl").asText(""));
            item.put("mime", info.path("mime").asText("image/jpeg"));
            item.put("width", Integer.valueOf(info.path("width").asInt()));
            item.put("height", Integer.valueOf(info.path("height").asInt()));
            item.put("license", license);
            item.put("artist", clean(meta.path("Artist").path("value").asText("")));
            item.put("licenseFree", Boolean.valueOf(isFreeLicense(license)));
            items.add(item);
        }
        return items;
    }

    /** 下载并入库；非自由许可直接拒绝，自由许可自动过审并写入署名。 */
    public Map<String, Object> importImage(String targetKey, String title, String caption) throws IOException {
        List<String> single = new ArrayList<String>();
        single.add(title);
        List<Map<String, Object>> items = details(single);
        if (items.isEmpty()) {
            throw new IOException("未在 Commons 找到该文件：" + title);
        }
        Map<String, Object> item = items.get(0);
        String license = String.valueOf(item.get("license"));
        if (!Boolean.TRUE.equals(item.get("licenseFree"))) {
            throw new ToiletMediaService.MediaException(403, "LICENSE_NOT_FREE",
                    "该图片许可为「" + license + "」，不属于可再分发的自由许可，已拒绝入库。");
        }
        byte[] bytes = download(String.valueOf(item.get("thumbUrl")));
        String safeName = title.replaceAll("[^A-Za-z0-9]+", "_");
        if (safeName.length() > 60) {
            safeName = safeName.substring(0, 60);
        }
        String attribution = "Wikimedia Commons｜" + title + "｜授权: " + license
                + "｜作者: " + item.get("artist") + "｜" + item.get("pageUrl");
        String finalCaption = caption == null || caption.trim().isEmpty()
                ? item.get("artist") + " / Wikimedia Commons" : caption.trim();
        Map<String, Object> stored = mediaService.upload(targetKey,
                new InMemoryMultipartFile("file", safeName, String.valueOf(item.get("mime")), bytes),
                finalCaption, attribution);
        Long assetId = ((Number) stored.get("assetId")).longValue();
        mediaService.approve(assetId.longValue(), "COMMONS_LICENSE_CHECK");
        Map<String, Object> result = new LinkedHashMap<String, Object>(stored);
        result.put("reviewStatus", "APPROVED");
        result.put("license", license);
        result.put("artist", item.get("artist"));
        result.put("attribution", attribution);
        result.put("message", "已抓取入库并自动过审（自由许可），乘客端会显示署名。");
        log.info("Commons 图片导入 target={} title={} license={}", targetKey, title, license);
        return result;
    }

    private boolean isFreeLicense(String license) {
        if (license == null) {
            return false;
        }
        String normalized = license.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (normalized.isEmpty()) {
            return false;
        }
        if (normalized.contains("bync") || normalized.contains("bynd") || normalized.contains("ncnd")) {
            return false;
        }
        for (String marker : FREE_MARKERS) {
            if (normalized.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static String clean(String value) {
        return value == null ? "" : value.replaceAll("<[^>]+>", " ").replace("&#160;", " ").trim();
    }

    private JsonNode api(Map<String, String> params) throws IOException {
        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (query.length() > 0) {
                query.append('&');
            }
            query.append(entry.getKey()).append('=').append(URLEncoder.encode(entry.getValue(), "UTF-8"));
        }
        return readJson(this.apiEndpoint + "?" + query);
    }

    private JsonNode readJson(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection(proxy);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(25000);
        conn.setRequestProperty("User-Agent", "metro2-toilet-finder/0.5 (license check before display)");
        conn.setRequestProperty("Accept", "application/json");
        InputStream stream = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (stream == null) {
            throw new IOException("Commons 接口返回 HTTP " + conn.getResponseCode());
        }
        try {
            JsonNode root = mapper.readTree(readAll(stream));
            JsonNode err = root.path("error");
            if (!err.isMissingNode()) {
                throw new IOException("Commons 接口报错 " + err.path("code").asText()
                        + "：" + err.path("info").asText());
            }
            return root;
        } finally {
            stream.close();
        }
    }

    private byte[] download(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection(proxy);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "metro2-toilet-finder/0.5 (license check before display)");
        int status = conn.getResponseCode();
        if (status >= 400) {
            throw new IOException("图片下载失败 HTTP " + status);
        }
        InputStream stream = conn.getInputStream();
        try {
            return readAll(stream);
        } finally {
            stream.close();
        }
    }

    private static byte[] readAll(InputStream stream) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = stream.read(chunk)) != -1) {
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }
}