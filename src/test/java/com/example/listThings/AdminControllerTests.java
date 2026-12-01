package com.example.listThings;

import com.example.listThings.entity.Category;
import com.example.listThings.entity.Item;
import com.example.listThings.repository.CategoryRepository;
import com.example.listThings.repository.ItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import com.example.listThings.entity.CategoryType;
import com.example.listThings.service.ItemService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AdminControllerTests {

    private static final String ITEMS = "/api/admin/items";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ItemService itemService;

    @MockitoBean
    private ItemRepository itemRepository;

    @MockitoBean
    private CategoryRepository categoryRepository;

    @MockitoBean
    private PlatformTransactionManager transactions;

    private final SimpleTransactionStatus transaction = new SimpleTransactionStatus();

    @BeforeEach
    void configureTransaction() {
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenReturn(transaction);
    }

    @Test
    void createsItemWithMultipleCategoriesAndDeduplicatesLinks() throws Exception {
        Category first = new Category();
        first.setId(2L);

        Category second = new Category();
        second.setId(7L);

        when(categoryRepository.findAllById(Set.of(2L, 7L)))
                .thenReturn(List.of(first, second));

        when(itemRepository.saveAndFlush(any(Item.class)))
                .thenAnswer(invocation -> {
                    Item item = invocation.getArgument(0);
                    item.setId(42L);
                    return item;
                });

        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Travel adapter","categoryIds":["2","7","2"]}
                            """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", ITEMS + "/42"));

        verify(categoryRepository).findAllById(Set.of(2L, 7L));

        verify(itemRepository).saveAndFlush(
                ArgumentMatchers.<Item>argThat(item ->
                        item.getCategories().size() == 2
                                && item.getCategories().containsAll(List.of(first, second))
                )
        );

        verify(itemRepository).flush();
        verify(transactions).commit(transaction);
    }

    @Test
    void createsItemWithoutCategories() throws Exception {
        when(itemRepository.saveAndFlush(any(Item.class)))
                .thenAnswer(invocation -> {
                    Item item = invocation.getArgument(0);
                    item.setId(42L);
                    return item;
                });

        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Umbrella","categoryIds":[]}
                            """))
                .andExpect(status().isCreated());

        verify(itemRepository).saveAndFlush(any(Item.class));
        verify(transactions).commit(transaction);
    }

    @Test
    void rejectsBlankNamesOnCreateAndRename() throws Exception {
        String body = """
                {"name":"  \u00a0  "}
                """;

        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Введите название вещи."));
        mvc.perform(put(ITEMS + "/42").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Введите название вещи."));
        verifyNoInteractions(itemRepository, categoryRepository);
    }

    @Test
    void rejectsNamesTooLongForMysql() throws Exception {
        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + "a".repeat(256) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Название должно содержать не более 255 символов."));
        verifyNoInteractions(itemRepository, categoryRepository);
    }

    @Test
    void rejectsMalformedCategoryIdBeforeInsert() throws Exception {
        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Umbrella","categoryIds":["invalid"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Указана недопустимая категория."));
        verifyNoInteractions(itemRepository, categoryRepository);
    }

    @Test
    void rollsBackItemWhenCategoryLinkFails() throws Exception {
        Category first = new Category();
        first.setId(2L);

        Category second = new Category();
        second.setId(999L);

        when(categoryRepository.findAllById(Set.of(2L, 999L)))
                .thenReturn(List.of(first, second));

        when(itemRepository.saveAndFlush(any(Item.class)))
                .thenAnswer(invocation -> {
                    Item item = invocation.getArgument(0);
                    item.setId(42L);
                    return item;
                });

        org.mockito.Mockito.doThrow(
                new DataIntegrityViolationException("foreign key")
        ).when(itemRepository).flush();

        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Umbrella","categoryIds":["2","999"]}
                            """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Одна из выбранных категорий больше не существует."));

        verify(itemRepository).saveAndFlush(any(Item.class));
        verify(itemRepository).flush();
        verify(transactions).rollback(transaction);
    }

    @Test
    void rejectsDuplicateNameOnCreateAndRename() throws Exception {
        when(itemRepository.saveAndFlush(any(Item.class)))
                .thenThrow(new DataIntegrityViolationException("unique name"));
        Item item = new Item();
        item.setId(42L);
        item.setName("Old name");

        when(itemRepository.findById(42L))
                .thenReturn(Optional.of(item));

        org.mockito.Mockito.doThrow(
                new DataIntegrityViolationException("unique name")
        ).when(itemRepository).flush();
        String body = """
                {"name":"Umbrella"}
                """;

        mvc.perform(post(ITEMS).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Вещь с таким названием уже существует."));
        mvc.perform(put(ITEMS + "/42").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Вещь с таким названием уже существует."));
    }

    @Test
    void trimsAndUpdatesNameWithoutChangingCategories() throws Exception {
        Item item = new Item();
        item.setId(42L);
        item.setName("Old name");

        Category category = new Category();
        category.setId(2L);
        item.getCategories().add(category);

        when(itemRepository.findById(42L))
                .thenReturn(Optional.of(item));

        mvc.perform(put(ITEMS + "/42").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"  New name  "}
                            """))
                .andExpect(status().isNoContent());

        assertEquals("New name", item.getName());
        assertEquals(Set.of(category), item.getCategories());

        verify(itemRepository).flush();
        verifyNoInteractions(categoryRepository);
        verify(transactions).commit(transaction);
    }

    @Test
    void replacesExistingLinksWithSelectedCategoriesAndDeduplicatesThem() throws Exception {
        Item item = new Item();
        item.setId(42L);
        item.setName("Old name");

        Category oldCategory = new Category();
        oldCategory.setId(1L);
        item.getCategories().add(oldCategory);

        Category first = new Category();
        first.setId(2L);

        Category second = new Category();
        second.setId(7L);

        when(itemRepository.findById(42L))
                .thenReturn(Optional.of(item));

        when(categoryRepository.findAllById(Set.of(2L, 7L)))
                .thenReturn(List.of(first, second));

        mvc.perform(put(ITEMS + "/42").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"New name","categoryIds":["2","7","2"]}
                            """))
                .andExpect(status().isNoContent());

        assertEquals("New name", item.getName());
        assertEquals(Set.of(first, second), item.getCategories());

        verify(categoryRepository).findAllById(Set.of(2L, 7L));
        verify(itemRepository, org.mockito.Mockito.times(2)).flush();
        verify(transactions).commit(transaction);
    }

    @Test
    void clearsAllLinksForAnEmptySelection() throws Exception {
        Item item = new Item();
        item.setId(42L);
        item.setName("Old name");

        Category category = new Category();
        category.setId(2L);
        item.getCategories().add(category);

        when(itemRepository.findById(42L))
                .thenReturn(Optional.of(item));

        when(categoryRepository.findAllById(Set.of()))
                .thenReturn(List.of());

        mvc.perform(put(ITEMS + "/42").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"Umbrella","categoryIds":[]}
                            """))
                .andExpect(status().isNoContent());

        assertEquals("Umbrella", item.getName());
        assertEquals(Set.of(), item.getCategories());

        verify(itemRepository, org.mockito.Mockito.times(2)).flush();
        verify(transactions).commit(transaction);
    }

    @Test
    void rollsBackNameAndLinkChangesWhenASelectedCategoryDoesNotExist() throws Exception {
        Item item = new Item();
        item.setId(42L);
        item.setName("Old name");

        Category oldCategory = new Category();
        oldCategory.setId(1L);
        item.getCategories().add(oldCategory);

        Category category = new Category();
        category.setId(2L);

        when(itemRepository.findById(42L))
                .thenReturn(Optional.of(item));

        when(categoryRepository.findAllById(Set.of(2L, 999L)))
                .thenReturn(List.of(category));

        mvc.perform(put(ITEMS + "/42").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"name":"New name","categoryIds":["2","999"]}
                            """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Одна из выбранных категорий больше не существует."));

        assertEquals(Set.of(oldCategory), item.getCategories());

        verify(itemRepository).flush();
        verify(transactions).rollback(transaction);
    }

    @Test
    void deletesOnlyTheItem() throws Exception {
        Item item = new Item();
        item.setId(42L);
        item.setName("Umbrella");

        Category category = new Category();
        category.setId(2L);
        item.getCategories().add(category);

        when(itemRepository.findById(42L))
                .thenReturn(Optional.of(item));

        mvc.perform(delete(ITEMS + "/42"))
                .andExpect(status().isNoContent());

        verify(itemRepository).findById(42L);
        verify(itemRepository).delete(item);
        verifyNoInteractions(categoryRepository);
        verify(transactions).commit(transaction);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "DELETE"})
    void reportsMissingItem(String method) throws Exception {
        var request = method.equals("PUT")
                ? put(ITEMS + "/42").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Umbrella\"}")
                : delete(ITEMS + "/42");

        mvc.perform(request)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Вещь уже удалена или не существует."));
    }

    @Test
    void returnsUniversalItemsWhenCategoryIdsAreNull() {
        Item item = new Item();
        item.setId(42L);
        item.setName("Umbrella");

        when(itemRepository.findItemsByCategoryType(CategoryType.UNIVERSAL))
                .thenReturn(List.of(item));

        var result = itemService.packingItems(null);

        assertEquals(1, result.size());
        assertEquals(42L, result.getFirst().id());
        assertEquals("Umbrella", result.getFirst().name());

        verify(itemRepository)
                .findItemsByCategoryType(CategoryType.UNIVERSAL);
    }
    @Test
    void returnsUniversalItemsWhenCategoryIdsAreEmpty() {
        Item item = new Item();
        item.setId(42L);
        item.setName("Umbrella");

        when(itemRepository.findItemsByCategoryType(CategoryType.UNIVERSAL))
                .thenReturn(List.of(item));

        var result = itemService.packingItems(List.of());

        assertEquals(1, result.size());
        assertEquals(42L, result.getFirst().id());
        assertEquals("Umbrella", result.getFirst().name());

        verify(itemRepository)
                .findItemsByCategoryType(CategoryType.UNIVERSAL);
    }
    @Test
    void returnsPackingItemsWhenCategoriesAreSelected() {
        Item first = new Item();
        first.setId(42L);
        first.setName("Passport");

        Item second = new Item();
        second.setId(43L);
        second.setName("Travel adapter");

        when(itemRepository.findPackingItems(
                CategoryType.UNIVERSAL, List.of(2L, 7L)))
                .thenReturn(List.of(first, second));

        var result = itemService.packingItems(List.of(2L, 7L));

        assertEquals(2, result.size());
        assertEquals(42L, result.get(0).id());
        assertEquals("Passport", result.get(0).name());
        assertEquals(43L, result.get(1).id());
        assertEquals("Travel adapter", result.get(1).name());

        verify(itemRepository)
                .findPackingItems(CategoryType.UNIVERSAL, List.of(2L, 7L));

        verifyNoMoreInteractions(itemRepository);
    }
}
