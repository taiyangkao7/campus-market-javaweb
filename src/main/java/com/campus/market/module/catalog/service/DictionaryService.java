package com.campus.market.module.catalog.service;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.module.catalog.repository.DictionaryRepository;
import com.campus.market.module.catalog.repository.DictionaryRepository.Entry;

@Service
@Transactional(readOnly = true)
public class DictionaryService {
    private final DictionaryRepository dictionaries;

    public DictionaryService(DictionaryRepository dictionaries) { this.dictionaries = dictionaries; }

    public record Dictionaries(List<Entry> categories, List<Entry> areas) { }

    public Dictionaries available() {
        return new Dictionaries(dictionaries.categories(), dictionaries.areas());
    }
}
