package com.ca.report.it.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component("qcAssets")
public class QcAssetVersionConfig
{
    @Value("${qc.asset-version:20261211}")
    private String version;

    public String getVersion()
    {
        return version;
    }
}
