package com.example.listThings;

import com.example.listThings.entity.Category;
import com.example.listThings.entity.CategoryType;
import com.example.listThings.entity.Item;
import com.example.listThings.repository.CategoryRepository;
import com.example.listThings.repository.ItemRepository;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.dao.DataIntegrityViolationException;
import org.hibernate.exception.ConstraintViolationException;
import java.sql.SQLException;

@SpringBootTest
@AutoConfigureMockMvc
class AdminCategoryControllerTests {

    private static final String CATEGORIES = "/api/admin/categories";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CategoryRepository categoryRepository;

    @MockitoBean
    private ItemRepository itemRepository;

    @MockitoBean
    private PlatformTransactionManager transactions;

    private final SimpleTransactionStatus transaction = new SimpleTransactionStatus();

    @BeforeEach
    void configureTransaction() {
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenReturn(transaction);
    }

    @Test
    void opensCategoryAdminPage() throws Exception {
        mvc.perform(get("/admin/categories"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/admin-categories.html"));
    }

    @Test
    void opensActivityAdminPage() throws Exception {
        mvc.perform(get("/admin/activities"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/admin-categories.html"));
    }

    @Test
    void preventsChangingAnActivityToAnOrdinaryCategory() throws Exception {
        var category = new Category();
        category.setId(7L);
        category.setName("Beach");
        category.setCategoryType(CategoryType.ACTIVITY);

        when(categoryRepository.findById(7L))
                .thenReturn(Optional.of(category));

        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content(body("Beach", "TRANSPORT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Тип цели поездки изменить нельзя."));

        assertEquals(CategoryType.ACTIVITY, category.getCategoryType());

        verify(categoryRepository).findById(7L);
        verifyNoMoreInteractions(categoryRepository);
        verifyNoInteractions(itemRepository);
        verify(transactions).rollback(transaction);
    }

    @Test
    void renamesAnActivityAndUpdatesItsItems() throws Exception {
        var category = new Category();
        category.setId(7L);
        category.setName("Old activity");
        category.setCategoryType(CategoryType.ACTIVITY);

        var firstItem = new Item();
        firstItem.setId(2L);

        var secondItem = new Item();
        secondItem.setId(3L);

        when(categoryRepository.findById(7L))
                .thenReturn(Optional.of(category));

        when(itemRepository.findAllById(Set.of(2L, 3L)))
                .thenReturn(List.of(firstItem, secondItem));

        when(itemRepository.findItemsByCategoryId(7L))
                .thenReturn(List.of());

        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Beach","type":"ACTIVITY","itemIds":["2","3"]}
                            """))
                .andExpect(status().isNoContent());

        assertEquals("Beach", category.getName());
        assertEquals(CategoryType.ACTIVITY, category.getCategoryType());

        assertEquals(Set.of(firstItem, secondItem), category.getItems());
        assertEquals(Set.of(category), firstItem.getCategories());
        assertEquals(Set.of(category), secondItem.getCategories());

        verify(categoryRepository).flush();
        verify(itemRepository).flush();
        verify(transactions).commit(transaction);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNIVERSAL", "TRANSPORT", "ACCOMMODATION", "ACTIVITY"})
    void createsCategoryWithAValidType(String type) throws Exception {
        mvc.perform(post(CATEGORIES).contentType(MediaType.APPLICATION_JSON)
                        .content(body("  Travel category  ", type)))
                .andExpect(status().isCreated());

        verify(categoryRepository).saveAndFlush(argThat(category ->
                "Travel category".equals(category.getName())
                        && category.getCategoryType() == CategoryType.valueOf(type)
        ));

        verify(transactions).commit(transaction);
    }

    @Test
    void editsNameAndType() throws Exception {
        var category = new Category();
        category.setId(7L);
        category.setName("Old name");
        category.setCategoryType(CategoryType.TRANSPORT);

        when(categoryRepository.findById(7L))
                .thenReturn(Optional.of(category));

        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content(body("New name", "ACCOMMODATION")))
                .andExpect(status().isNoContent());

        assertEquals("New name", category.getName());
        assertEquals(CategoryType.ACCOMMODATION, category.getCategoryType());

        verify(categoryRepository).findById(7L);
        verify(categoryRepository).flush();
        verifyNoInteractions(itemRepository);
        verify(transactions).commit(transaction);
    }

    @Test
    void deletesCategoryInATransaction() throws Exception {
        var category = new Category();
        category.setId(7L);

        when(categoryRepository.findById(7L))
                .thenReturn(Optional.of(category));

        mvc.perform(delete(CATEGORIES + "/7"))
                .andExpect(status().isNoContent());

        verify(transactions).getTransaction(any(TransactionDefinition.class));
        verify(categoryRepository).findById(7L);
        verify(categoryRepository).delete(category);
        verifyNoMoreInteractions(categoryRepository);
        verifyNoInteractions(itemRepository);
        verify(transactions).commit(transaction);
    }

    @Test
    void rejectsBlankAndOverlongNames() throws Exception {
        mvc.perform(post(CATEGORIES).contentType(MediaType.APPLICATION_JSON)
                        .content(body("  \u00a0  ", "UNIVERSAL")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Введите название категории."));
        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content(body("a".repeat(101), "UNIVERSAL")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Название категории должно содержать не более 100 символов."));

        verifyNoInteractions(categoryRepository, itemRepository);
    }

    @Test
    void rejectsUnknownAndMissingTypes() throws Exception {
        mvc.perform(post(CATEGORIES).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Hotel", "UNKNOWN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Выберите допустимый тип категории."));
        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Hotel"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Выберите допустимый тип категории."));

        verifyNoInteractions(categoryRepository, itemRepository);
    }

    @Test
    void reportsDuplicateNamesOnCreateAndUpdate() throws Exception {
        var category = new Category();
        category.setId(7L);
        category.setName("Old name");
        category.setCategoryType(CategoryType.ACCOMMODATION);

        when(categoryRepository.findById(7L))
                .thenReturn(Optional.of(category));

        var exception = new DataIntegrityViolationException(
                "Duplicate category name",
                new ConstraintViolationException(
                        "Duplicate entry",
                        new SQLException("Duplicate entry", "23000", 1062),
                        "categories.uq_categories_name"
                )
        );

        when(categoryRepository.saveAndFlush(any(Category.class)))
                .thenThrow(exception);

        doThrow(exception)
                .when(categoryRepository).flush();

        String body = body("Hotel", "ACCOMMODATION");

        mvc.perform(post(CATEGORIES).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Категория с таким названием уже существует."));

        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Категория с таким названием уже существует."));

        verify(transactions, times(2)).rollback(transaction);
    }

    @Test
    void reportsMissingCategoryOnUpdateAndDelete() throws Exception {
        when(categoryRepository.findById(7L))
                .thenReturn(Optional.empty());

        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content(body("Hotel", "ACCOMMODATION")))
                .andExpect(status().isNotFound());

        mvc.perform(delete(CATEGORIES + "/7"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Категория уже удалена или не существует."));

        verify(categoryRepository, times(2)).findById(7L);
        verifyNoMoreInteractions(categoryRepository);
    }

    @Test
    void rollsBackAndReturnsSafeMessageWhenDeleteFails() throws Exception {
        var category = new Category();
        category.setId(7L);

        when(categoryRepository.findById(7L))
                .thenReturn(Optional.of(category));

        doThrow(new TransientDataAccessResourceException("database unavailable"))
                .when(categoryRepository).delete(category);

        mvc.perform(delete(CATEGORIES + "/7"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Не удалось выполнить операцию с категориями. Попробуйте ещё раз."));

        verify(categoryRepository).delete(category);
        verify(transactions).rollback(transaction);
    }

    @Test
    void createsCategoryWithMultipleItemsAndDeduplicatesThem() throws Exception {
        var firstItem = new Item();
        firstItem.setId(2L);

        var secondItem = new Item();
        secondItem.setId(3L);

        when(itemRepository.findAllById(Set.of(2L, 3L)))
                .thenReturn(List.of(firstItem, secondItem));

        mvc.perform(post(CATEGORIES).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Rail","type":"TRANSPORT","itemIds":["2","3","2"]}
                            """))
                .andExpect(status().isCreated());

        var captor = ArgumentCaptor.forClass(Category.class);

        verify(categoryRepository).saveAndFlush(captor.capture());

        var category = captor.getValue();

        assertEquals("Rail", category.getName());
        assertEquals(CategoryType.TRANSPORT, category.getCategoryType());

        assertEquals(Set.of(category), firstItem.getCategories());
        assertEquals(Set.of(category), secondItem.getCategories());
        assertEquals(Set.of(firstItem, secondItem), category.getItems());

        verify(itemRepository).findAllById(Set.of(2L, 3L));
        verify(itemRepository).flush();
        verify(transactions).commit(transaction);
    }

    @Test
    void replacesTheCategoryAssignmentsOnEdit() throws Exception {
        var category = new Category();
        category.setId(7L);
        category.setName("Rail");
        category.setCategoryType(CategoryType.TRANSPORT);

        var oldItem = new Item();
        oldItem.setId(1L);

        var firstItem = new Item();
        firstItem.setId(2L);

        var secondItem = new Item();
        secondItem.setId(3L);

        oldItem.getCategories().add(category);
        firstItem.getCategories().add(category);

        category.getItems().add(oldItem);
        category.getItems().add(firstItem);

        when(categoryRepository.findById(7L))
                .thenReturn(Optional.of(category));

        when(itemRepository.findItemsByCategoryId(7L))
                .thenReturn(List.of(oldItem, firstItem));

        when(itemRepository.findAllById(Set.of(2L, 3L)))
                .thenReturn(List.of(firstItem, secondItem));

        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Rail","type":"TRANSPORT","itemIds":["2","3","2"]}
                            """))
                .andExpect(status().isNoContent());

        assertEquals(Set.of(firstItem, secondItem), category.getItems());
        assertEquals(Set.of(), oldItem.getCategories());
        assertEquals(Set.of(category), firstItem.getCategories());
        assertEquals(Set.of(category), secondItem.getCategories());

        verify(itemRepository).findAllById(Set.of(2L, 3L));
        verify(categoryRepository).flush();
        verify(itemRepository).flush();
        verify(transactions).commit(transaction);
    }

    @Test
    void clearsLinksForAnEmptySelectionWithoutDeletingItems() throws Exception {
        var category = new Category();
        category.setId(7L);
        category.setName("Rail");
        category.setCategoryType(CategoryType.TRANSPORT);

        var item = new Item();
        item.setId(2L);

        item.getCategories().add(category);
        category.getItems().add(item);

        when(categoryRepository.findById(7L))
                .thenReturn(Optional.of(category));

        when(itemRepository.findAllById(Set.of()))
                .thenReturn(List.of());

        when(itemRepository.findItemsByCategoryId(7L))
                .thenReturn(List.of(item));

        mvc.perform(put(CATEGORIES + "/7").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Rail","type":"TRANSPORT","itemIds":[]}
                            """))
                .andExpect(status().isNoContent());

        assertEquals(Set.of(), category.getItems());
        assertEquals(Set.of(), item.getCategories());

        verify(categoryRepository).flush();
        verify(itemRepository).findAllById(Set.of());
        verify(itemRepository).findItemsByCategoryId(7L);
        verify(itemRepository).flush();
        verifyNoMoreInteractions(itemRepository);
        verify(transactions).commit(transaction);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rollsBackCategoryChangesForNonexistentItems(boolean creating) throws Exception {
        var item = new Item();
        item.setId(2L);

        when(itemRepository.findAllById(Set.of(2L, 999L)))
                .thenReturn(List.of(item));

        if (!creating) {
            var category = new Category();
            category.setId(7L);
            category.setName("Old name");
            category.setCategoryType(CategoryType.TRANSPORT);

            when(categoryRepository.findById(7L))
                    .thenReturn(Optional.of(category));
        }

        var request = creating ? post(CATEGORIES) : put(CATEGORIES + "/7");

        mvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Rail","type":"TRANSPORT","itemIds":["2","999"]}
                            """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "Одна из выбранных вещей больше не существует. Откройте форму заново."));

        verify(itemRepository).findAllById(Set.of(2L, 999L));
        verifyNoMoreInteractions(itemRepository);

        if (creating) {
            verifyNoInteractions(categoryRepository);
        } else {
            verify(categoryRepository).findById(7L);
            verify(categoryRepository).flush();
        }
        verify(transactions).rollback(transaction);
    }

    private static String body(String name, String type) {
        return """
                {"name":"%s","type":"%s"}
                """.formatted(name, type);
    }
}
