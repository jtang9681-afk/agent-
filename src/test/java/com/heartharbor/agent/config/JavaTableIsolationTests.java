package com.heartharbor.agent.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.heartharbor.agent.domain.UserAccount;
import com.heartharbor.agent.repository.UserAccountRepository;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

@DataJpaTest(properties = {
        "spring.jpa.hibernate.naming.physical-strategy=com.heartharbor.agent.config.JavaTableNamingStrategy",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class JavaTableIsolationTests {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserAccountRepository users;

    @Test
    @Sql(statements = {
            "create table user_accounts (id int primary key, password_hash varchar(128), roles_csv varchar(256))",
            "insert into user_accounts values (7, 'python-hash-sentinel', 'ROLE_USER')"
    })
    void allJavaTablesIncludingRoleCollectionsAreIsolatedFromPythonTables() {
        UserAccount user = new UserAccount();
        user.setUsername("java-isolation-test");
        user.setPassword("test-hash");
        user.setDisplayName("Isolation Test");
        user.setRoles(Set.of("ROLE_USER"));
        users.saveAndFlush(user);

        assertThat(jdbc.queryForObject("select count(*) from java_user_accounts", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select role from java_user_account_roles", String.class))
                .isEqualTo("ROLE_USER");
        assertThat(jdbc.queryForObject("select password_hash from user_accounts where id = 7", String.class))
                .isEqualTo("python-hash-sentinel");
        assertThat(jdbc.queryForList(
                "select table_name from information_schema.tables where upper(table_schema) = 'PUBLIC'",
                String.class).stream().map(name -> name.toLowerCase(Locale.ROOT))
                .filter(name -> !name.equals("user_accounts")))
                .isNotEmpty().allMatch(name -> name.startsWith("java_"));
    }
}
