package io.github.hoangluongtran0309.vietnam.einvoice.autoconfigure;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class EInvoiceAutoConfigurationMetadataTest {

    // Read next to the compiled class: Spring Boot's own jar ships a resource with the same path.
    private static final String METADATA = "META-INF/spring-autoconfigure-metadata.properties";

    @Test
    void processorGeneratesMetadataForEveryAutoConfiguration() throws IOException {
        Properties metadata = new Properties();
        String location = EInvoiceAutoConfiguration.class.getProtectionDomain().getCodeSource().getLocation() + METADATA;
        try (InputStream input = URI.create(location).toURL().openStream()) {
            metadata.load(input);
        }

        assertThat(metadata).containsKey(EInvoiceAutoConfiguration.class.getName());
        assertThat(metadata).containsKey(EInvoiceXmlAutoConfiguration.class.getName());
    }
}
