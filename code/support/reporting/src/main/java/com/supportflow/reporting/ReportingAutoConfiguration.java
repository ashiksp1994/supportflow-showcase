package com.supportflow.reporting;

import com.supportflow.directory.DirectoryAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

@AutoConfiguration(after = DirectoryAutoConfiguration.class)
@ComponentScan
public class ReportingAutoConfiguration {
}
