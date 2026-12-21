package com.supportflow.web;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.utils.SpringDocUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Iterator;

@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

    static {
        // The logged-in user comes from the token, not the request: keep it out of the API docs.
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(CurrentUser.class);
    }

    /**
     * Our records are null-safe by default (JSpecify @NullMarked), so every component is required in the
     * API spec unless it is annotated @Nullable. Generated TypeScript types then say `name: string`, not `name?: string`.
     */
    @Bean
    ModelConverter recordComponentsAreRequiredUnlessNullable() {
        return new ModelConverter() {
            @Override
            @SuppressWarnings("rawtypes")
            public @Nullable Schema resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
                Schema<?> schema = chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
                Class<?> raw = Json.mapper().constructType(type.getType()).getRawClass();
                if (schema != null && raw.isRecord() && raw.getPackageName().startsWith("com.supportflow")) {
                    var model = schema.get$ref() != null ? context.getDefinedModels().get(raw.getSimpleName()) : schema;
                    if (model != null) {
                        model.setRequired(Arrays.stream(raw.getRecordComponents())
                                .filter(c -> !c.getAnnotatedType().isAnnotationPresent(Nullable.class))
                                .map(RecordComponent::getName)
                                .toList());
                    }
                }
                return schema;
            }
        };
    }
}
