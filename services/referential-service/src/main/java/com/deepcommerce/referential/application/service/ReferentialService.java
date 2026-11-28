package com.deepcommerce.referential.application.service;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.referential.domain.entity.CodeItem;
import com.deepcommerce.referential.domain.entity.CodeTable;
import com.deepcommerce.referential.domain.entity.ReferentialEntry;
import com.deepcommerce.referential.domain.repository.CodeItemRepository;
import com.deepcommerce.referential.domain.repository.CodeTableRepository;
import com.deepcommerce.referential.domain.repository.ReferentialEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReferentialService {
    private final ReferentialEntryRepository repository;
    private final CodeTableRepository codeTableRepository;
    private final CodeItemRepository codeItemRepository;

    public ReferentialEntry findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }

    public Page<ReferentialEntry> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public List<ReferentialEntry> findByCategory(String category) {
        return repository.findByCategoryAndActiveTrue(category);
    }

    @Transactional
    public ReferentialEntry create(ReferentialEntry entry) {
        return repository.save(entry);
    }

    @Transactional
    public ReferentialEntry update(Long id, ReferentialEntry update) {
        ReferentialEntry entry = findById(id);
        if (update.getCategory() != null) entry.setCategory(update.getCategory());
        if (update.getCode() != null) entry.setCode(update.getCode());
        if (update.getValue() != null) entry.setValue(update.getValue());
        if (update.getLocale() != null) entry.setLocale(update.getLocale());
        entry.setActive(update.isActive());
        return repository.save(entry);
    }

    // ---- Code Table operations ----

    public CodeTable findCodeTable(String tableCode) {
        return codeTableRepository.findByTableCode(tableCode)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Code table not found: " + tableCode));
    }

    public List<CodeItem> findCodeItems(String tableCode, String locale) {
        return codeItemRepository.findByTableCodeAndLocaleAndActiveTrueOrderBySortOrder(tableCode, locale);
    }

    public Map<String, String> getCodeMap(String tableCode, String locale) {
        return findCodeItems(tableCode, locale).stream()
                .collect(Collectors.toMap(CodeItem::getItemCode, CodeItem::getItemValue));
    }

    @Transactional
    public CodeTable createCodeTable(CodeTable table) {
        return codeTableRepository.save(table);
    }

    @Transactional
    public CodeItem createCodeItem(CodeItem item) {
        return codeItemRepository.save(item);
    }
}
