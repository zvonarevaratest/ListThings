package com.example.listThings.service;

import com.example.listThings.entity.CategoryType;
import com.example.listThings.repository.CategoryRepository;
import com.example.listThings.repository.ItemRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;


@Service
public class CategoryService {

    private static final String INSERT_CATEGORY = "INSERT INTO categories (name, category_type) VALUES (?, ?)";

    private final CategoryRepository categoryRepository;
    private final ItemRepository itemRepository;

    public CategoryService(CategoryRepository categoryRepository,
                           ItemRepository itemRepository) {
        this.categoryRepository = categoryRepository;
        this.itemRepository = itemRepository;
    }

    @Transactional(readOnly = true)
    public List<Category> categories() {
        return categoryRepository.findAllWithItemCount()
                .stream()
                .map(row -> new Category(
                        row[0].toString(),
                        (String) row[1],
                        ((CategoryType) row[2]).name(),
                        (Long) row[3]
                ))
                .toList();
    }

    @Transactional
    public void create(String nameValue, String typeValue, List<String> itemIdValues) {
        String name = validatedName(nameValue);
        CategoryType type = validatedType(typeValue);
        Set<Long> itemIds = validatedItemIds(itemIdValues);

        var items = itemRepository.findAllById(itemIds);

        if (items.size() != itemIds.size()) {
            throw new ServiceException(
                    ServiceException.Kind.INVALID_INPUT,
                    "Одна из выбранных вещей больше не существует. Откройте форму заново."
            );
        }

        var category = new com.example.listThings.entity.Category();
        category.setName(name);
        category.setCategoryType(type);

        try {
            categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException exception) {
            if (isDuplicateCategoryName(exception)) {
                throw new ServiceException(
                        ServiceException.Kind.DUPLICATE_NAME,
                        "Категория с таким названием уже существует.",
                        exception
                );
            }

            throw exception;
        }

        for (var item : items) {
            item.getCategories().add(category);
            category.getItems().add(item);
        }

        try {
            itemRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new ServiceException(
                    ServiceException.Kind.INVALID_INPUT,
                    "Одна из выбранных вещей больше не существует. Откройте форму заново.",
                    exception
            );
        }
    }

    @Transactional
    public void update(long id, String nameValue, String typeValue, List<String> itemIdValues) {
        String name = validatedName(nameValue);
        CategoryType type = validatedType(typeValue);
        Set<Long> itemIds = validatedItemIds(itemIdValues);

        var category = categoryRepository.findById(id)
                .orElseThrow(() -> new ServiceException(
                        ServiceException.Kind.NOT_FOUND,
                        "Категория уже удалена или не существует."
                ));

        if (category.getCategoryType() == CategoryType.ACTIVITY
                && type != CategoryType.ACTIVITY) {
            throw new ServiceException(
                    ServiceException.Kind.INVALID_INPUT,
                    "Тип цели поездки изменить нельзя."
            );
        }

        category.setName(name);
        category.setCategoryType(type);

        try {
            categoryRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            if (isDuplicateCategoryName(exception)) {
                throw new ServiceException(
                        ServiceException.Kind.DUPLICATE_NAME,
                        "Категория с таким названием уже существует.",
                        exception
                );
            }

            throw exception;
        }

        if (itemIdValues != null) {
            var newItems = itemRepository.findAllById(itemIds);

            if (newItems.size() != itemIds.size()) {
                throw new ServiceException(
                        ServiceException.Kind.INVALID_INPUT,
                        "Одна из выбранных вещей больше не существует. Откройте форму заново."
                );
            }

            var oldItems = itemRepository.findItemsByCategoryId(id);

            for (var item : oldItems) {
                if (!newItems.contains(item)) {
                    item.getCategories().remove(category);
                    category.getItems().remove(item);
                }
            }

            for (var item : newItems) {
                item.getCategories().add(category);
                category.getItems().add(item);
            }

            try {
                itemRepository.flush();
            } catch (DataIntegrityViolationException exception) {
                throw new ServiceException(
                        ServiceException.Kind.INVALID_INPUT,
                        "Одна из выбранных вещей больше не существует. Откройте форму заново.",
                        exception
                );
            }
        }
    }

    @Transactional
    public void delete(long id) {
        var category = categoryRepository.findById(id)
                .orElseThrow(() -> new ServiceException(
                        ServiceException.Kind.NOT_FOUND,
                        "Категория уже удалена или не существует."
                ));

        categoryRepository.delete(category);
    }

    @Transactional(readOnly = true)
    public List<CatalogCategory> catalogCategories() {
        return categoryRepository.findAllByOrderByNameAsc()
                .stream()
                .map(category -> new CatalogCategory(
                        category.getId(),
                        category.getName(),
                        category.getCategoryType().name()
                ))
                .toList();
    }


    private static Set<Long> validatedItemIds(List<String> values) {
        Set<Long> ids = new LinkedHashSet<>();
        if (values == null) {
            return ids;
        }
        for (String value : values) {
            try {
                long id = Long.parseLong(value);
                if (id <= 0) {
                    throw new NumberFormatException();
                }
                ids.add(id);
            } catch (NumberFormatException exception) {
                throw new ServiceException(ServiceException.Kind.INVALID_INPUT, "Указан недопустимый ID вещи.");
            }
        }
        return ids;
    }

    private static String validatedName(String value) {
        String name = value == null ? "" : value.replaceAll("(?U)^\\s+|\\s+$", "");
        if (name.isEmpty()) {
            throw new ServiceException(ServiceException.Kind.INVALID_INPUT, "Введите название категории.");
        }
        if (name.codePointCount(0, name.length()) > 100) {
            throw new ServiceException(ServiceException.Kind.INVALID_INPUT,
                    "Название категории должно содержать не более 100 символов.");
        }
        return name;
    }

    private static CategoryType validatedType(String value) {
        try {
            return CategoryType.valueOf(value == null ? "" : value);
        } catch (IllegalArgumentException exception) {
            throw new ServiceException(ServiceException.Kind.INVALID_INPUT, "Выберите допустимый тип категории.");
        }
    }

    public record Category(String id, String name, String type, long itemCount) {
    }

    public record CatalogCategory(long id, String name, String type) {
    }

    private boolean isDuplicateCategoryName(DataIntegrityViolationException exception) {
        Throwable cause = exception;

        while (cause != null) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation) {
                String constraint = violation.getConstraintName();

                return "uq_categories_name".equals(constraint)
                        || "categories.uq_categories_name".equals(constraint);
            }

            cause = cause.getCause();
        }

        return false;
    }
}
