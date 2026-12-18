package com.linkpulse.analytics.tracking;

import com.linkpulse.analytics.entity.Browser;
import com.linkpulse.analytics.entity.DeviceType;
import com.linkpulse.analytics.entity.OperatingSystem;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Lightweight heuristic User-Agent classifier. It intentionally extracts only three coarse enum dimensions
 * (device type, browser family, operating-system family) to keep storage bounded and privacy impact minimal.
 */
@Component
public class UserAgentParser {

    private static final Pattern BOT_PATTERN = Pattern.compile(
            "(?i)(bot|crawler|spider|slurp|facebookexternalhit|bingpreview|headlesschrome|lighthouse|whatsapp|telegrambot|discordbot)");

    public UserAgentInfo parse(String userAgentHeader) {
        if (userAgentHeader == null || userAgentHeader.isBlank()) {
            return new UserAgentInfo(DeviceType.OTHER, Browser.OTHER, OperatingSystem.OTHER);
        }
        String ua = userAgentHeader.toLowerCase(Locale.ROOT);
        if (BOT_PATTERN.matcher(ua).find()) {
            return new UserAgentInfo(DeviceType.BOT, Browser.OTHER, OperatingSystem.OTHER);
        }
        return new UserAgentInfo(detectDevice(ua), detectBrowser(ua), detectOs(ua));
    }

    private DeviceType detectDevice(String ua) {
        if (ua.contains("ipad") || ua.contains("tablet")
                || (ua.contains("android") && !ua.contains("mobile"))) {
            return DeviceType.TABLET;
        }
        if (ua.contains("mobile") || ua.contains("iphone") || ua.contains("ipod") || ua.contains("windows phone")) {
            return DeviceType.MOBILE;
        }
        if (ua.contains("windows") || ua.contains("macintosh") || ua.contains("mac os x")
                || ua.contains("x11") || ua.contains("linux") || ua.contains("cros")) {
            return DeviceType.DESKTOP;
        }
        return DeviceType.OTHER;
    }

    private Browser detectBrowser(String ua) {
        if (ua.contains("edg/") || ua.contains("edge/") || ua.contains("edga/") || ua.contains("edgios/")) {
            return Browser.EDGE;
        }
        if (ua.contains("opr/") || ua.contains("opera")) {
            return Browser.OPERA;
        }
        if (ua.contains("chrome/") || ua.contains("crios/") || ua.contains("chromium/")) {
            return Browser.CHROME;
        }
        if (ua.contains("firefox/") || ua.contains("fxios/")) {
            return Browser.FIREFOX;
        }
        if (ua.contains("safari/")) {
            return Browser.SAFARI;
        }
        if (ua.contains("curl/")) {
            return Browser.CURL;
        }
        return Browser.OTHER;
    }

    private OperatingSystem detectOs(String ua) {
        if (ua.contains("android")) {
            return OperatingSystem.ANDROID;
        }
        if (ua.contains("iphone") || ua.contains("ipad") || ua.contains("ipod")) {
            return OperatingSystem.IOS;
        }
        if (ua.contains("windows")) {
            return OperatingSystem.WINDOWS;
        }
        if (ua.contains("mac os x") || ua.contains("macintosh")) {
            return OperatingSystem.MACOS;
        }
        if (ua.contains("linux") || ua.contains("x11") || ua.contains("cros")) {
            return OperatingSystem.LINUX;
        }
        return OperatingSystem.OTHER;
    }
}
