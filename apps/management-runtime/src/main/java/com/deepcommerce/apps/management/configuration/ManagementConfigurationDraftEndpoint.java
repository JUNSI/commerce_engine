package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Verified operator access to the Management-owned draft workspace. */
@RestController
@Profile("management-api & !management-worker")
@RequestMapping("/internal/management/configuration-drafts")
@ConditionalOnProperty(prefix = "ce.configuration-drafts.http", name = "enabled", havingValue = "true")
class ManagementConfigurationDraftEndpoint extends DraftHttpSupport {
    private final ManagementConfigurationDrafts drafts;

    ManagementConfigurationDraftEndpoint(ManagementConfigurationDrafts drafts, ObjectMapper mapper) {
        super(mapper);
        this.drafts = drafts;
    }

    record Draft(long id, String key, String value, String description, long version) {
        static Draft from(ConfigEntry entry) {
            return new Draft(entry.getId(), entry.getConfigKey(), entry.getConfigValue(), entry.getDescription(), entry.getVersion());
        }
    }

    record Create(String key, String value, String description) {}
    record Update(JsonNode expectedVersion, String value, String description) {}

    @GetMapping
    ResponseEntity<Result<PageResult<Draft>>> list(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        requireAdmin(channel);
        if (page < 0 || size < 1 || size > 200) {
            throw invalid();
        }
        var pageRequest = PageRequest.of(page, size, Sort.by("configKey", "id"));
        return result(HttpStatus.OK, PageResult.of(drafts.pageActiveDrafts(authorization, pageRequest).map(Draft::from)));
    }

    @GetMapping("/{id}")
    ResponseEntity<Result<Draft>> detail(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel, @PathVariable("id") long id) {
        requireAdmin(channel);
        requirePositive(id);
        return result(HttpStatus.OK, Draft.from(drafts.findActiveDraft(authorization, id)));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result<Draft>> create(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel, HttpServletRequest request) {
        requireAdmin(channel);
        var command = body(request, Create.class);
        if (command.value() == null) {
            throw invalid();
        }
        return result(HttpStatus.CREATED, Draft.from(
                drafts.createActiveDraft(authorization, command.key(), command.value(), command.description())));
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result<Draft>> update(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel, @PathVariable("id") long id,
            HttpServletRequest request) {
        requireAdmin(channel);
        requirePositive(id);
        var command = body(request, Update.class);
        JsonNode version = command.expectedVersion();
        if (version == null || !version.isIntegralNumber() || !version.canConvertToLong()
                || version.longValue() < 0 || command.value() == null) {
            throw invalid();
        }
        return result(HttpStatus.OK, Draft.from(drafts.updateActiveDraft(
                authorization, id, version.longValue(), command.value(), command.description())));
    }
}
