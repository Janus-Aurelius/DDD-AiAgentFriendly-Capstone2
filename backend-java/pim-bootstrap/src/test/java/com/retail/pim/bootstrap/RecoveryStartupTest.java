package com.retail.pim.bootstrap;

import java.net.InetAddress;
import java.util.List;

import com.retail.pim.catalog.PimCatalogApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.server.AbstractConfigurableWebServerFactory;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.config.TaskManagementConfigUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = PimApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"pim.agent.read-enabled=true", "server.address=0.0.0.0"})
@ActiveProfiles("standalone")
class RecoveryStartupTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private RequestMappingHandlerMapping requestMappingHandlerMapping;

    @Autowired
    private TestRestTemplate http;

    @Test
    void recoveryExposesOnlyLoopbackReadinessEvenWithAgentReadEnabled() {
        assertThat(context.getBean(AbstractConfigurableWebServerFactory.class).getAddress())
                .isEqualTo(InetAddress.getLoopbackAddress());
        assertThat(requestMappingHandlerMapping.getHandlerMethods().keySet())
                .flatExtracting(mapping -> mapping.getPatternValues())
                .containsExactlyInAnyOrderElementsOf(List.of("/health", "/error", "/error"));
        assertThat(context.containsBean(TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME))
                .isFalse();
        assertThat(context.getBeansOfType(org.springframework.kafka.config.KafkaListenerEndpointRegistry.class))
                .isEmpty();

        assertThat(http.getForEntity("/health", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(http.getForEntity("/api/v1/catalog/published-skus?sku=TEST", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.postForEntity("/api/v1/compliance/recalls", "{}", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.getForEntity("/api/v1/governance/rules", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.postForEntity("/api/v1/governance/rules", "{}", String.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void directCatalogStartupFailsClosed() {
        assertThatThrownBy(() -> PimCatalogApplication.main(new String[0]))
                .isInstanceOf(IllegalStateException.class);
    }
}
