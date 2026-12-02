package org.qainsights.jmeter.ai.utils;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

import org.apache.jmeter.util.JMeterUtils;

public final class JMeterElementLabels {
    private JMeterElementLabels() {
    }

    public static String forClassName(String className) {
        String simple = className.substring(className.lastIndexOf('.') + 1);
        if (simple.endsWith("Gui")) {
            simple = simple.substring(0, simple.length() - 3);
        }
        return switch (simple) {
            case "HttpTestSample", "HTTPSamplerProxy" -> label("web_testing_title", "HTTP Request");
            case "GraphQLHTTPSampler" -> label("graphql_http_sampler_title", "GraphQL HTTP Request");
            case "TestPlan" -> label("test_plan", "Test Plan");
            case "ThreadGroup" -> label("threadgroup", "Thread Group");
            case "TransactionController" -> label("transaction_controller_title", "Transaction Controller");
            case "GenericController" -> label("logic_controller_title", "Simple Controller");
            case "ConfigTestElement" -> label("url_config_title", "HTTP Request Defaults");
            case "Arguments" -> label("user_defined_variables", "User Defined Variables");
            case "Assertion", "ResponseAssertion" -> label("assertion_title", "Response Assertion");
            case "JSONPathAssertion" -> label("json_assertion_title", "JSON Assertion");
            case "JSONPostProcessor" -> label("json_post_processor_title", "JSON Extractor");
            case "RegexExtractor" -> label("regex_extractor_title", "Regular Expression Extractor");
            case "RegExUserParameters" -> label("regex_params_title", "RegEx User Parameters");
            case "HtmlExtractor" -> label("html_extractor_title", "CSS Selector Extractor");
            case "HeaderManager" -> label("header_manager_title", "HTTP Header Manager");
            case "CookieManager" -> label("cookie_manager_title", "HTTP Cookie Manager");
            case "CacheManager" -> label("cache_manager_title", "HTTP Cache Manager");
            case "AuthManager" -> label("auth_manager_title", "HTTP Authorization Manager");
            case "JDBCSampler" -> beanLabel("protocol.jdbc.sampler.JDBCSampler");
            case "FTPSampler" -> label("ftp_testing_title", "FTP Request");
            case "JavaSampler" -> label("java_request", "Java Request");
            case "SystemSampler" -> label("system_sampler_title", "OS Process Sampler");
            case "TCPSampler" -> label("tcp_sample_title", "TCP Sampler");
            case "CSVDataSet" -> beanLabel("config.CSVDataSet");
            case "RunTime" -> label("runtime_controller_title", "Runtime Controller");
            case "OnceOnlyController" -> label("once_only_controller_title", "Once Only Controller");
            case "ForeachController" -> label("foreach_controller_title", "ForEach Controller");
            case "InterleaveControl" -> label("interleave_control_title", "Interleave Controller");
            case "CounterConfig" -> label("counter_config_title", "Counter");
            case "RandomVariableConfig" -> beanLabel("config.RandomVariableConfig");
            case "JSR223PostProcessor" -> beanLabel("extractor.JSR223PostProcessor");
            case "JSR223PreProcessor" -> beanLabel("modifiers.JSR223PreProcessor");
            case "JSR223Sampler" -> beanLabel("protocol.java.sampler.JSR223Sampler");
            default -> humanize(simple);
        };
    }

    private static String label(String key, String fallback) {
        return JMeterUtils.getResString(key, fallback);
    }

    static String beanLabel(String bean) {
        Locale locale = JMeterUtils.getLocale();
        try {
            return ResourceBundle.getBundle("org.apache.jmeter." + bean + "Resources",
                    locale == null ? Locale.getDefault() : locale)
                    .getString("displayName");
        } catch (MissingResourceException e) {
            return humanize(bean.substring(bean.lastIndexOf('.') + 1));
        }
    }

    private static String humanize(String value) {
        if (value.isBlank()) {
            return "JMeter Element";
        }
        String name = value.endsWith("Proxy") && value.length() > "Proxy".length()
                ? value.substring(0, value.length() - "Proxy".length()) : value;
        return name
                .replaceAll("([a-z])([A-Z])", "$1 $2")
                .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2")
                .trim()
                .replace("Http", "HTTP")
                .replace("Jsr", "JSR")
                .replace("Csv", "CSV")
                .replace("Json", "JSON")
                .replace("Xpath", "XPath")
                .replace("Jdbc", "JDBC")
                .replace("Ftp", "FTP")
                .replace("Tcp", "TCP")
                .replace("Jms", "JMS");
    }
}
