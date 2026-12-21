package zechs.zplex.suggestions.service;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import zechs.zplex.common.model.UserAccess;
import zechs.zplex.suggestions.model.SearchSuggestion;
import zechs.zplex.suggestions.model.Suggestion;
import zechs.zplex.suggestions.repository.SuggestionsRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.logging.Logger;

@Service
public class SuggestionService {

    private static final Logger logger = Logger.getLogger(SuggestionService.class.getName());
    private static final String DAILY_KEY = "#utcDay.toString() + ':' + #count + ':' + #access.accessKey()";
    private final SuggestionsRepository repository;

    public SuggestionService(SuggestionsRepository repository) {
        this.repository = repository;
    }

    @Cacheable(value = "suggestions", key = DAILY_KEY, unless = "#result.isEmpty()")
    public List<Suggestion> getSuggestions(LocalDate utcDay, int count, UserAccess access) {
        logger.info("Cache miss for suggestions with count=" + count);
        return repository.getSuggestions(count, access);
    }

    @Cacheable(value = "searchSuggestions", key = DAILY_KEY, unless = "#result.isEmpty()")
    public List<SearchSuggestion> getSearchSuggestions(LocalDate utcDay, int count, UserAccess access) {
        logger.info("Cache miss for search suggestions with count=" + count);
        return repository.getSearchSuggestions(count, access);
    }
}