package com.paylink.paylink.billerintegration;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** File-system handoff settings for NetCo's daily batch exchange. */
@ConfigurationProperties(prefix = "paylink.billers.netco")
record NetCoBatchSettings(Path outboundDirectory, Path inboundDirectory, String exportCron,
    String resultCron) {
}
