package com.deepcommerce.configuration.domain.ownership;

import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ConfigEntryOwnershipRepository extends Repository<ConfigEntryOwnership, Long> {
    String SCOPED_DRAFTS = """
            select draft from ConfigEntry draft, ConfigEntryOwnership ownership
            where draft.id = ownership.configEntryId
              and ownership.tenantId = :tenant and ownership.maisonId = :maison
            """;

    ConfigEntryOwnership save(ConfigEntryOwnership ownership);

    @Query(SCOPED_DRAFTS + " and ownership.configKey = :configKey")
    Optional<ConfigEntry> findDraft(@Param("tenant") String tenant, @Param("maison") String maison,
                                  @Param("configKey") String configKey);

    @Query(SCOPED_DRAFTS + " and draft.id = :entryId")
    Optional<ConfigEntry> findDraftById(@Param("tenant") String tenant, @Param("maison") String maison,
                                      @Param("entryId") long entryId);

    @Query(SCOPED_DRAFTS)
    Page<ConfigEntry> pageDrafts(@Param("tenant") String tenant, @Param("maison") String maison, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(SCOPED_DRAFTS + " and draft.id = :entryId")
    Optional<ConfigEntry> lockDraft(@Param("tenant") String tenant, @Param("maison") String maison,
                                   @Param("entryId") long entryId);
}
