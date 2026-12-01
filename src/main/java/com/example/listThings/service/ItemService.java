package com.example.listThings.service;

import com.example.listThings.entity.CategoryType;
import com.example.listThings.repository.CategoryRepository;
import com.example.listThings.repository.ItemRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class ItemService {

    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;

    public ItemService(
            JdbcTemplate jdbc,
            ItemRepository itemRepository,
            CategoryRepository categoryRepository
    ) {
        this.itemRepository = itemRepository;
        this.categoryRepository = categoryRepository;
    }

    @Transactional(readOnly = true)
    public List<Item> items() {
        return itemRepository.findAllWithCategories()
                .stream()
                .map(item -> new Item(
                        item.getId().toString(),
                        item.getName(),
                        item.getCategories().stream()
                                .sorted(java.util.Comparator.comparing(
                                        category -> category.getName()))
                                .map(category -> new Category(
                                        category.getId().toString(),
                                        category.getName()
                                ))
                                .toList()
                ))
                .toList();
    }

    @Transactional
    public long create(String nameValue, List<String> categoryIdValues) {
        String name = validatedName(nameValue);
        Set<Long> categoryIds = validatedCategoryIds(categoryIdValues);

        var categories = categoryRepository.findAllById(categoryIds);

        if (categories.size() != categoryIds.size()) {
            throw new ServiceException(
                    ServiceException.Kind.INVALID_INPUT,
                    "Одна из выбранных категорий больше не существует."
            );
        }

        var item = new com.example.listThings.entity.Item();
        item.setName(name);

        try {
            itemRepository.saveAndFlush(item);
        } catch (DataIntegrityViolationException exception) {
            throw new ServiceException(
                    ServiceException.Kind.DUPLICATE_NAME,
                    "Вещь с таким названием уже существует.",
                    exception
            );
        }

        item.getCategories().addAll(categories);

        try {
            itemRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ServiceException(
                    ServiceException.Kind.INVALID_INPUT,
                    "Одна из выбранных категорий больше не существует.",
                    exception
            );
        }

        return item.getId();
    }
    @Transactional
    public void update(long id, String nameValue, List<String> categoryIdValues) {
        String name = validatedName(nameValue);
        Set<Long> categoryIds = validatedCategoryIds(categoryIdValues);

        var item = itemRepository.findById(id)
                .orElseThrow(() -> new ServiceException(
                        ServiceException.Kind.NOT_FOUND,
                        "Вещь уже удалена или не существует."
                ));

        item.setName(name);

        try {
            itemRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ServiceException(
                    ServiceException.Kind.DUPLICATE_NAME,
                    "Вещь с таким названием уже существует.",
                    exception
            );
        }

        if (categoryIdValues != null) {
            var categories = categoryRepository.findAllById(categoryIds);

            if (categories.size() != categoryIds.size()) {
                throw new ServiceException(
                        ServiceException.Kind.INVALID_INPUT,
                        "Одна из выбранных категорий больше не существует."
                );
            }

            item.getCategories().clear();
            item.getCategories().addAll(categories);

            try {
                itemRepository.flush();
            } catch (DataIntegrityViolationException exception) {
                throw new ServiceException(
                        ServiceException.Kind.INVALID_INPUT,
                        "Одна из выбранных категорий больше не существует.",
                        exception
                );
            }
        }
    }

    @Transactional
    public void delete(long id) {
        var item = itemRepository.findById(id)
                .orElseThrow(() -> new ServiceException(
                        ServiceException.Kind.NOT_FOUND,
                        "Вещь уже удалена или не существует."
                ));

        itemRepository.delete(item);
    }

    @Transactional(readOnly = true)
    public List<PackingItem> packingItems(List<Long> categoryIds) {
        var items = categoryIds == null || categoryIds.isEmpty()
                ? itemRepository.findItemsByCategoryType(CategoryType.UNIVERSAL)
                : itemRepository.findPackingItems(CategoryType.UNIVERSAL, categoryIds);

        return items.stream()
                .map(item -> new PackingItem(
                        item.getId(),
                        item.getName()
                ))
                .toList();
    }

    private static Set<Long> validatedCategoryIds(List<String> values) {
        Set<Long> ids = new LinkedHashSet<>();
        if (values != null) {
            for (String value : values) {
                try {
                    long id = Long.parseLong(value);
                    if (id <= 0) {
                        throw new NumberFormatException();
                    }
                    ids.add(id);
                } catch (NumberFormatException exception) {
                    throw new ServiceException(ServiceException.Kind.INVALID_INPUT, "Указана недопустимая категория.");
                }
            }
        }
        return ids;
    }

    private static String validatedName(String value) {
        String name = value == null ? "" : value.replaceAll("(?U)^\\s+|\\s+$", "");
        if (name.isEmpty()) {
            throw new ServiceException(ServiceException.Kind.INVALID_INPUT, "Введите название вещи.");
        }
        if (name.codePointCount(0, name.length()) > 255) {
            throw new ServiceException(ServiceException.Kind.INVALID_INPUT,
                    "Название должно содержать не более 255 символов.");
        }
        return name;
    }

    public record PackingItem(long id, String name) {
    }

    public record Item(String id, String name, List<Category> categories) {
    }

    public record Category(String id, String name) {
    }
}
