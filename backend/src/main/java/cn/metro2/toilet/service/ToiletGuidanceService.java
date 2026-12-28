package cn.metro2.toilet.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 厕所指引文案生成。默认用确定性模板，保证没有大模型也能用；
 * 配置 app.ai.api-key 后改走 OpenAI 兼容接口润色，失败自动回退模板。
 */
@Service
public class ToiletGuidanceService {
    private static final Logger log = LoggerFactory.getLogger(ToiletGuidanceService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final String apiKey;
    private final String endpoint;
    private final String model;

    public ToiletGuidanceService(@Value("${app.ai.api-key:}") String apiKey,
                                 @Value("${app.ai.endpoint:https://api.openai.com/v1/chat/completions}") String endpoint,
                                 @Value("${app.ai.model:gpt-4o-mini}") String model) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.endpoint = endpoint == null || endpoint.trim().isEmpty()
                ? "https://api.openai.com/v1/chat/completions" : endpoint.trim();
        this.model = model == null || model.trim().isEmpty() ? "gpt-4o-mini" : model.trim();
    }

    public Map<String, Object> guide(Map<String, Object> payload) {
        String station = text(payload.get("stationName"), "该站点");
        String toilet = text(payload.get("toiletName"), "目标厕所");
        String scope = text(payload.get("scopeLabel"), "待确认");
        String distance = text(payload.get("distanceMeters"), "") + " 米";
        List<String> steps = stringList(payload.get("steps"));
        String template = render(station, toilet, scope, distance, steps);
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("templateText", template);
        if (apiKey.isEmpty()) {
            result.put("generatedBy", "TEMPLATE");
            result.put("aiHint", "未配置大模型 Key（AI_GUIDANCE_API_KEY），当前为确定性模板指引。");
            result.put("guidance", template);
        } else {
            String polished = callModel(station, toilet, scope, distance, steps);
            result.put("generatedBy", polished == null ? "TEMPLATE_FALLBACK" : "LLM");
            result.put("guidance", polished == null ? template : polished);
        }
        result.put("disclaimer", "指引依据高德步行数据与站内历史资料生成，站内设施未经实地核实，请以现场标识为准。");
        return result;
    }

    private String render(String station, String toilet, String scope, String distance, List<String> steps) {
        StringBuilder builder = new StringBuilder();
        builder.append("从").append(station).append("出发前往").append(toilet)
                .append("（").append(scope).append("，约").append(distance).append("）。\n");
        if ("站内".equals(scope) || "疑似站内（待确认）".equals(scope)) {
            builder.append("这是站内设施：先刷卡进闸，按站台层导向牌走，进闸前无法使用。\n");
        } else {
            builder.append("这是站外设施：需要出站或进入对应建筑，注意付费区内无法直达。\n");
        }
        if (steps.isEmpty()) {
            builder.append("暂无分段路线，可点击「高德APP导航」直接前往。\n");
        } else {
            for (int i = 0; i < steps.size(); i++) {
                builder.append(i + 1).append("）").append(steps.get(i)).append("\n");
            }
        }
        builder.append("到附近后留意墙面与吊挂的卫生间指示牌；如与指引不符，请以现场标识为准。");
        return builder.toString();
    }

    private String callModel(String station, String toilet, String scope, String distance, List<String> steps) {
        try {
            Map<String, Object> system = new LinkedHashMap<String, Object>();
            system.put("role", "system");
            system.put("content", "你是广州地铁2号线的站内指引助手。用简洁中文口语化说明怎么走，"
                    + "保留分段顺序和距离，不要编造未在输入中出现的设施或出口。");
            Map<String, Object> user = new LinkedHashMap<String, Object>();
            user.put("role", "user");
            user.put("content", "站点=" + station + "; 目标=" + toilet + "; 位置=" + scope
                    + "; 距离=" + distance + "; 分段=" + String.join(" | ", steps));
            Map<String, Object> body = new LinkedHashMap<String, Object>();
            body.put("model", model);
            body.put("temperature", Double.valueOf(0.3));
            body.put("messages", java.util.Arrays.asList(system, user));
            HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            OutputStream out = conn.getOutputStream();
            try {
                out.write(mapper.writeValueAsBytes(body));
            } finally {
                out.close();
            }
            InputStream in = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in == null) {
                return null;
            }
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            try {
                while ((read = in.read(chunk)) != -1) {
                    buffer.write(chunk, 0, read);
                }
            } finally {
                in.close();
            }
            JsonNode root = mapper.readTree(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            return content.trim().isEmpty() ? null : content.trim();
        } catch (Exception ex) {
            log.error("调用大模型失败，回退模板指引：{}", ex.getMessage());
            return null;
        }
    }

    private static String text(Object value, String fallback) {
        if (value == null || String.valueOf(value).trim().isEmpty()) {
            return fallback;
        }
        return String.valueOf(value).trim();
    }

    private static List<String> stringList(Object value) {
        List<String> list = new ArrayList<String>();
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item != null) {
                    list.add(String.valueOf(item));
                }
            }
        }
        return list;
    }
}