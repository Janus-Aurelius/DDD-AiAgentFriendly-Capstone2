package com.retail.pim.catalog.infrastructure.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.retail.pim.catalog.domain.valueobjects.AttributeValue;
import com.retail.pim.catalog.domain.valueobjects.DigitalAsset;
import com.retail.pim.catalog.domain.valueobjects.Dimensions;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * JPA AttributeConverters for PostgreSQL JSONB columns.
 */
public class JsonbConverters {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    private static String unwrapIfQuoted(String dbData) {
        if (dbData == null) return null;
        String trimmed = dbData.trim();
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length() >= 2) {
            try {
                return objectMapper.readValue(trimmed, String.class);
            } catch (Exception ignored) {
                return trimmed.substring(1, trimmed.length() - 1);
            }
        }
        return trimmed;
    }

    @Converter(autoApply = false)
    public static class AttributeMapConverter implements AttributeConverter<Map<String, AttributeValue>, String> {

        private static final ObjectReader ATTRIBUTE_READER = objectMapper
                .readerFor(new TypeReference<Map<String, AttributeDto>>() {})
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

        public static class AttributeDto {
            public String type;
            public Object value;
            public String unit;

            public AttributeDto() {}
            public AttributeDto(String type, Object value, String unit) {
                this.type = type;
                this.value = value;
                this.unit = unit;
            }
        }

        @Override
        public String convertToDatabaseColumn(Map<String, AttributeValue> attributeMap) {
            if (attributeMap == null || attributeMap.isEmpty()) {
                return "{}";
            }
            try {
                Map<String, AttributeDto> serialized = new HashMap<>();
                for (Map.Entry<String, AttributeValue> entry : attributeMap.entrySet()) {
                    AttributeValue av = entry.getValue();
                    serialized.put(entry.getKey(), new AttributeDto(av.getType().name(), av.getValue(), av.getUnit()));
                }
                return objectMapper.writeValueAsString(serialized);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Error serializing AttributeValue map to JSONB", e);
            }
        }

        @Override
        public Map<String, AttributeValue> convertToEntityAttribute(String rawData) {
            String dbData = unwrapIfQuoted(rawData);
            if (dbData == null || dbData.isBlank() || dbData.equals("{}")) {
                return new HashMap<>();
            }
            try {
                Map<String, AttributeDto> rawMap = ATTRIBUTE_READER.readValue(dbData);
                if (rawMap == null) {
                    throw new IllegalArgumentException("Stored attributes must be a JSON object");
                }
                Map<String, AttributeValue> result = new HashMap<>();
                for (Map.Entry<String, AttributeDto> entry : rawMap.entrySet()) {
                    AttributeDto dto = entry.getValue();
                    if (dto == null || dto.type == null) {
                        throw new IllegalArgumentException("Missing type for stored attribute '" + entry.getKey() + "'");
                    }
                    AttributeValue.AttributeType type = AttributeValue.AttributeType.valueOf(dto.type);
                    boolean valid = switch (type) {
                        case NUMBER -> dto.value instanceof Number;
                        case BOOLEAN -> dto.value instanceof Boolean;
                        case STRING -> dto.value instanceof String;
                        case JSON, LOCALIZED_STRING -> dto.value != null;
                    };
                    if (!valid) {
                        throw new IllegalArgumentException("Invalid " + type + " value for stored attribute '" + entry.getKey() + "'");
                    }
                    result.put(entry.getKey(), new AttributeValue(type, dto.value, dto.unit));
                }
                return result;
            } catch (IOException e) {
                throw new IllegalArgumentException("Error deserializing JSONB to AttributeValue map", e);
            }
        }
    }

    @Converter(autoApply = false)
    public static class GenericMapConverter implements AttributeConverter<Map<String, Object>, String> {
        @Override
        public String convertToDatabaseColumn(Map<String, Object> attribute) {
            if (attribute == null || attribute.isEmpty()) return null;
            try {
                return objectMapper.writeValueAsString(attribute);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Error serializing snapshot map to JSONB", e);
            }
        }

        @Override
        public Map<String, Object> convertToEntityAttribute(String rawData) {
            String dbData = unwrapIfQuoted(rawData);
            if (dbData == null || dbData.isBlank() || dbData.equals("{}")) return null;
            try {
                return objectMapper.readValue(dbData, new TypeReference<>() {});
            } catch (IOException e) {
                throw new IllegalArgumentException("Error deserializing JSONB snapshot to map", e);
            }
        }
    }

    @Converter(autoApply = false)
    public static class LocalizedDescriptionsConverter implements AttributeConverter<Map<String, String>, String> {
        @Override
        public String convertToDatabaseColumn(Map<String, String> attribute) {
            if (attribute == null || attribute.isEmpty()) return "{}";
            try {
                return objectMapper.writeValueAsString(attribute);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Error serializing localized descriptions to JSONB", e);
            }
        }

        @Override
        public Map<String, String> convertToEntityAttribute(String rawData) {
            String dbData = unwrapIfQuoted(rawData);
            if (dbData == null || dbData.isBlank() || dbData.equals("{}")) return new HashMap<>();
            try {
                return objectMapper.readValue(dbData, new TypeReference<>() {});
            } catch (IOException e) {
                throw new IllegalArgumentException("Error deserializing localized descriptions from JSONB", e);
            }
        }
    }

    @Converter(autoApply = false)
    public static class DimensionsConverter implements AttributeConverter<Dimensions, String> {
        public static class DimensionsDto {
            public BigDecimal length;
            public BigDecimal width;
            public BigDecimal height;
            public BigDecimal weight;
            public String unit;

            public DimensionsDto() {}
            public DimensionsDto(Dimensions d) {
                this.length = d.getLength();
                this.width = d.getWidth();
                this.height = d.getHeight();
                this.weight = d.getWeight();
                this.unit = d.getUnit();
            }
        }

        @Override
        public String convertToDatabaseColumn(Dimensions attribute) {
            if (attribute == null) return null;
            try {
                return objectMapper.writeValueAsString(new DimensionsDto(attribute));
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Error serializing Dimensions to JSONB", e);
            }
        }

        @Override
        public Dimensions convertToEntityAttribute(String rawData) {
            String dbData = unwrapIfQuoted(rawData);
            if (dbData == null || dbData.isBlank()) return null;
            try {
                DimensionsDto dto = objectMapper.readValue(dbData, DimensionsDto.class);
                return new Dimensions(dto.length, dto.width, dto.height, dto.weight, dto.unit);
            } catch (IOException e) {
                throw new IllegalArgumentException("Error deserializing Dimensions from JSONB", e);
            }
        }
    }

    @Converter(autoApply = false)
    public static class DigitalAssetsConverter implements AttributeConverter<List<DigitalAsset>, String> {
        public static class AssetDto {
            public String id;
            public String url;
            public String type;
            public boolean primaryImage;

            public AssetDto() {}
            public AssetDto(DigitalAsset a) {
                this.id = a.getId().toString();
                this.url = a.getUrl();
                this.type = a.getType().name();
                this.primaryImage = a.isPrimaryImage();
            }
        }

        @Override
        public String convertToDatabaseColumn(List<DigitalAsset> attribute) {
            if (attribute == null || attribute.isEmpty()) return "[]";
            try {
                List<AssetDto> dtos = attribute.stream().map(AssetDto::new).toList();
                return objectMapper.writeValueAsString(dtos);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Error serializing DigitalAssets to JSONB", e);
            }
        }

        @Override
        public List<DigitalAsset> convertToEntityAttribute(String rawData) {
            String dbData = unwrapIfQuoted(rawData);
            if (dbData == null || dbData.isBlank() || dbData.equals("[]")) return new ArrayList<>();
            try {
                List<AssetDto> dtos = objectMapper.readValue(dbData, new TypeReference<>() {});
                return dtos.stream()
                        .map(d -> new DigitalAsset(
                                UUID.fromString(d.id),
                                d.url,
                                DigitalAsset.AssetType.valueOf(d.type),
                                d.primaryImage
                        ))
                        .toList();
            } catch (IOException e) {
                throw new IllegalArgumentException("Error deserializing DigitalAssets from JSONB", e);
            }
        }
    }

    @Converter(autoApply = false)
    public static class StringSetConverter implements AttributeConverter<Set<String>, String> {
        @Override
        public String convertToDatabaseColumn(Set<String> attribute) {
            if (attribute == null || attribute.isEmpty()) return "{}";
            try {
                Map<String, Boolean> map = new HashMap<>();
                for (String s : attribute) {
                    map.put(s, true);
                }
                return objectMapper.writeValueAsString(map);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Error serializing Set<String> to JSONB", e);
            }
        }

        @Override
        public Set<String> convertToEntityAttribute(String rawData) {
            String dbData = unwrapIfQuoted(rawData);
            if (dbData == null || dbData.isBlank() || dbData.equals("{}") || dbData.equals("[]")) return new HashSet<>();
            try {
                JsonNode json = objectMapper.readTree(dbData);
                Set<String> keys = new HashSet<>();
                if (json.isArray()) {
                    for (JsonNode key : json) {
                        if (!key.isTextual() || key.textValue().isBlank()) {
                            throw new IllegalArgumentException("Stored set arrays must contain nonblank strings");
                        }
                        keys.add(key.textValue());
                    }
                } else if (json.isObject()) {
                    json.fields().forEachRemaining(entry -> {
                        if (entry.getKey().isBlank() || !entry.getValue().isBoolean() || !entry.getValue().booleanValue()) {
                            throw new IllegalArgumentException("Stored set objects must map nonblank keys to true");
                        }
                        keys.add(entry.getKey());
                    });
                } else {
                    throw new IllegalArgumentException("Stored sets must be JSON arrays or objects");
                }
                return keys;
            } catch (IOException e) {
                throw new IllegalArgumentException("Error deserializing JSONB to Set<String>", e);
            }
        }
    }

    @Converter(autoApply = false)
    public static class StringMapConverter implements AttributeConverter<Map<String, String>, String> {
        @Override
        public String convertToDatabaseColumn(Map<String, String> attribute) {
            if (attribute == null || attribute.isEmpty()) return "{}";
            try {
                return objectMapper.writeValueAsString(attribute);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Error serializing Map<String, String> to JSONB", e);
            }
        }

        @Override
        public Map<String, String> convertToEntityAttribute(String rawData) {
            String dbData = unwrapIfQuoted(rawData);
            if (dbData == null || dbData.isBlank() || dbData.equals("{}")) return new HashMap<>();
            try {
                JsonNode json = objectMapper.readTree(dbData);
                if (!json.isObject()) {
                    throw new IllegalArgumentException("Stored status maps must be JSON objects");
                }
                Map<String, String> statuses = new HashMap<>();
                json.fields().forEachRemaining(entry -> {
                    if (entry.getKey().isBlank() || !entry.getValue().isTextual() || entry.getValue().textValue().isBlank()) {
                        throw new IllegalArgumentException("Stored status maps must contain nonblank keys and text values");
                    }
                    statuses.put(entry.getKey(), entry.getValue().textValue());
                });
                return statuses;
            } catch (IOException e) {
                throw new IllegalArgumentException("Error deserializing JSONB to Map<String, String>", e);
            }
        }
    }
}
