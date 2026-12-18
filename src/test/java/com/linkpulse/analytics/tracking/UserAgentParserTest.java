package com.linkpulse.analytics.tracking;

import com.linkpulse.analytics.entity.Browser;
import com.linkpulse.analytics.entity.DeviceType;
import com.linkpulse.analytics.entity.OperatingSystem;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserAgentParserTest {

    private final UserAgentParser parser = new UserAgentParser();

    @Test
    void windowsChromeIsDesktopChromeOnWindows() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.DESKTOP, Browser.CHROME, OperatingSystem.WINDOWS));
    }

    @Test
    void iphoneSafariIsMobileSafariOnIos() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.MOBILE, Browser.SAFARI, OperatingSystem.IOS));
    }

    @Test
    void ipadSafariIsTabletSafariOnIos() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (iPad; CPU OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.TABLET, Browser.SAFARI, OperatingSystem.IOS));
    }

    @Test
    void androidPhoneIsMobileChromeOnAndroid() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.MOBILE, Browser.CHROME, OperatingSystem.ANDROID));
    }

    @Test
    void androidWithoutMobileTokenIsTablet() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (Linux; Android 13; SM-X700) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.TABLET, Browser.CHROME, OperatingSystem.ANDROID));
    }

    @Test
    void edgeIsDetectedBeforeChrome() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36 Edg/124.0");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.DESKTOP, Browser.EDGE, OperatingSystem.WINDOWS));
    }

    @Test
    void operaIsDetectedBeforeChrome() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36 OPR/109.0");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.DESKTOP, Browser.OPERA, OperatingSystem.WINDOWS));
    }

    @Test
    void linuxFirefox() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (X11; Linux x86_64; rv:125.0) Gecko/20100101 Firefox/125.0");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.DESKTOP, Browser.FIREFOX, OperatingSystem.LINUX));
    }

    @Test
    void macSafari() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.DESKTOP, Browser.SAFARI, OperatingSystem.MACOS));
    }

    @Test
    void crawlersAreClassifiedAsBots() {
        UserAgentInfo info = parser.parse("Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.BOT, Browser.OTHER, OperatingSystem.OTHER));
    }

    @Test
    void curlIsRecognisedAsCliClient() {
        UserAgentInfo info = parser.parse("curl/8.5.0");
        assertThat(info).isEqualTo(new UserAgentInfo(DeviceType.OTHER, Browser.CURL, OperatingSystem.OTHER));
    }

    @Test
    void missingOrUnknownUserAgentsFallBackToOther() {
        assertThat(parser.parse(null)).isEqualTo(new UserAgentInfo(DeviceType.OTHER, Browser.OTHER, OperatingSystem.OTHER));
        assertThat(parser.parse("   ")).isEqualTo(new UserAgentInfo(DeviceType.OTHER, Browser.OTHER, OperatingSystem.OTHER));
        assertThat(parser.parse("SomeWeirdClient/1.0")).isEqualTo(new UserAgentInfo(DeviceType.OTHER, Browser.OTHER, OperatingSystem.OTHER));
    }
}
