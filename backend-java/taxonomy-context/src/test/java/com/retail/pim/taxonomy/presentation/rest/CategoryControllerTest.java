package com.retail.pim.taxonomy.presentation.rest;

import com.retail.pim.taxonomy.domain.model.CategoryNode;
import com.retail.pim.taxonomy.domain.repository.CategoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CategoryControllerTest {

    private InMemoryCategoryRepo repository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        repository = new InMemoryCategoryRepo();
        CategoryController controller = new CategoryController(repository);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    @DisplayName("POST /api/v1/categories and GET /api/v1/categories/{id}/tree should create and return category subtree")
    void shouldCreateAndGetCategoryTree() throws Exception {
        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"ELEC\",\"name\":\"Electronics\",\"description\":\"Tech\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("ELEC"));

        CategoryNode root = repository.findByCode("ELEC").orElseThrow();
        CategoryNode child = repository.save(CategoryNode.createChild("AUDIO", "Audio", "Sound", root.getId(), root.getLevel()));

        mockMvc.perform(get("/api/v1/categories/{id}/tree", root.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category.code").value("ELEC"))
                .andExpect(jsonPath("$.children[0].category.code").value("AUDIO"));

        mockMvc.perform(get("/api/v1/categories/{id}/descendants", root.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(child.getId().toString()));
    }

    private static class InMemoryCategoryRepo implements CategoryRepository {
        private final Map<UUID, CategoryNode> store = new ConcurrentHashMap<>();

        @Override
        public CategoryNode save(CategoryNode node) {
            store.put(node.getId(), node);
            return node;
        }

        @Override
        public Optional<CategoryNode> findById(UUID id) {
            return Optional.ofNullable(store.get(id));
        }

        @Override
        public Optional<CategoryNode> findByCode(String code) {
            return store.values().stream().filter(n -> n.getCode().equalsIgnoreCase(code)).findFirst();
        }

        @Override
        public List<CategoryNode> findAllRoots() {
            return store.values().stream().filter(n -> n.getParentId() == null).toList();
        }

        @Override
        public List<CategoryNode> findAll() {
            return new ArrayList<>(store.values());
        }

        @Override
        public List<CategoryNode> findAncestors(UUID categoryId) {
            return List.of();
        }

        @Override
        public List<CategoryNode> findDescendants(UUID categoryId) {
            return store.values().stream().filter(n -> categoryId.equals(n.getParentId())).toList();
        }

        @Override
        public void moveCategory(UUID categoryId, UUID newParentId) {
        }

        @Override
        public void deleteById(UUID id) {
            store.remove(id);
        }

        @Override
        public boolean existsByCode(String code) {
            return findByCode(code).isPresent();
        }
    }
}
