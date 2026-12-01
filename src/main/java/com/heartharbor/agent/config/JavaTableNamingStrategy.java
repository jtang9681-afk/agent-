package com.heartharbor.agent.config;

import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.engine.jdbc.env.spi.JdbcEnvironment;

/** Isolates Java mappings from the incompatible Python tables in the shared local schema. */
public class JavaTableNamingStrategy extends CamelCaseToUnderscoresNamingStrategy {

    @Override
    public Identifier toPhysicalTableName(Identifier name, JdbcEnvironment jdbcEnvironment) {
        Identifier physicalName = super.toPhysicalTableName(name, jdbcEnvironment);
        return physicalName == null ? null
                : Identifier.toIdentifier("java_" + physicalName.getText(), physicalName.isQuoted());
    }
}
