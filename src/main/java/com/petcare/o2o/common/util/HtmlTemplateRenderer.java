package com.petcare.o2o.common.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
public class HtmlTemplateRenderer {

    public String render(String templatePath, Map<String, String> variables) {
        String html = loadTemplate(templatePath);
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            String token = "{{" + entry.getKey() + "}}";
            String safeVal = entry.getValue() == null ? "" : HtmlUtils.htmlEscape(entry.getValue());
            html = html.replace(token, safeVal);
        }
        return html;
    }

    private String loadTemplate(String templatePath) {
        ClassPathResource resource = new ClassPathResource(templatePath);
        try (InputStream is = resource.getInputStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot load email template: " + templatePath, ex);
        }
    }
}
