package cn.metro2.toilet.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 返回本机可供手机访问的局域网 IPv4 地址，供页面生成扫码入口。 */
@RestController
@RequestMapping("/api/v1/access")
public class AccessInfoController {

    @GetMapping("/addresses")
    public List<Map<String, Object>> addresses() {
        List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                String display = ni.getDisplayName() == null ? ni.getName() : ni.getDisplayName();
                String lower = display.toLowerCase(Locale.ROOT);
                if (lower.contains("vethernet") || lower.contains("hyper-v") || lower.contains("wsl")
                        || lower.contains("default switch") || lower.contains("virtualbox")
                        || lower.contains("vmware") || lower.contains("bluetooth") || lower.contains("蓝牙")) {
                    continue;
                }
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress address = ia.getAddress();
                    if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                        Map<String, Object> item = new LinkedHashMap<String, Object>();
                        item.put("name", display);
                        item.put("ip", address.getHostAddress());
                        item.put("hotspot", Boolean.valueOf(address.getHostAddress().startsWith("192.168.137.")));
                        list.add(item);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        Collections.sort(list, (left, right) -> {
            boolean hotLeft = Boolean.TRUE.equals(left.get("hotspot"));
            boolean hotRight = Boolean.TRUE.equals(right.get("hotspot"));
            return Boolean.compare(hotLeft, hotRight);
        });
        return list;
    }
}