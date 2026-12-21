package zechs.zplex.catalog;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.service.UserAccessService;
import zechs.zplex.common.model.PaginatedResponse;

@RestController
@RequestMapping("/api/catalog")
public class CatalogBrowseController {
    private final CatalogBrowseRepository repository;
    private final UserAccessService accessService;

    public CatalogBrowseController(CatalogBrowseRepository repository, UserAccessService accessService) {
        this.repository = repository;
        this.accessService = accessService;
    }

    @GetMapping("/collections")
    public PaginatedResponse<CollectionSummary> collections(
            @RequestParam(defaultValue = "1") @Min(1) int pageNumber,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int pageSize,
            @AuthenticationPrincipal User user) {
        return repository.collections(user.getAccountId(), accessService.getAccess(user), pageNumber, pageSize);
    }

    @GetMapping("/collections/{collectionId}/titles")
    public PaginatedResponse<CatalogTitle> collectionTitles(
            @PathVariable @Min(1) int collectionId,
            @RequestParam(defaultValue = "1") @Min(1) int pageNumber,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int pageSize,
            @AuthenticationPrincipal User user) {
        return repository.collectionTitles(user.getAccountId(), accessService.getAccess(user), pageNumber, pageSize, collectionId);
    }

    @GetMapping("/people")
    public PaginatedResponse<PersonSummary> people(
            @RequestParam(defaultValue = "") @Size(max = 120) String q,
            @RequestParam(defaultValue = "1") @Min(1) int pageNumber,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int pageSize,
            @AuthenticationPrincipal User user) {
        return repository.people(user.getAccountId(), accessService.getAccess(user), pageNumber, pageSize, q.strip());
    }

    @GetMapping("/people/titles")
    public PaginatedResponse<CatalogTitle> personTitles(
            @RequestParam @NotBlank @Size(max = 120) String personKey,
            @RequestParam(defaultValue = "1") @Min(1) int pageNumber,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int pageSize,
            @AuthenticationPrincipal User user) {
        return repository.personTitles(user.getAccountId(), accessService.getAccess(user), pageNumber, pageSize, personKey.strip());
    }
}
