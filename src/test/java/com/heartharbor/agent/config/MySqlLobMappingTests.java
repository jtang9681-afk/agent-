package com.heartharbor.agent.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.heartharbor.agent.domain.KnowledgeChunk;
import jakarta.persistence.Entity;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.mapping.Column;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

class MySqlLobMappingTests {

    @Test
    void mysqlDialectUsesLargeTextColumnsForKnowledgeAndOtherLongText() throws Exception {
        var registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .build();
        try {
            var sources = new MetadataSources(registry);
            var scanner = new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
            for (var candidate : scanner.findCandidateComponents("com.heartharbor.agent.domain")) {
                sources.addAnnotatedClass(Class.forName(candidate.getBeanClassName()));
            }
            var metadata = sources.buildMetadata();
            var knowledge = metadata.getEntityBinding(KnowledgeChunk.class.getName()).getTable();
            assertThat(knowledge.getColumn(new Column("content")).getSqlType(metadata)).isEqualTo("mediumtext");
            assertThat(knowledge.getColumn(new Column("embeddingJson")).getSqlType(metadata)).isEqualTo("mediumtext");
            for (var table : metadata.collectTableMappings()) {
                for (var column : table.getColumns()) {
                    assertThat(column.getSqlType(metadata))
                            .as("%s.%s must accommodate long UTF-8 content", table.getName(), column.getName())
                            .isNotEqualTo("tinytext");
                }
            }
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
