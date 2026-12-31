package com.aic4j.config;

import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.autoconfigure.sql.init.SqlDataSourceScriptDatabaseInitializer;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.sql.init.DatabaseInitializationMode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * 统一决定建表脚本、历史字段升级和初始授权的执行权限。
 * <p>
 * prod 启动一律只校验，外部旧配置中的 always 不能重新打开脚本。
 * 独立迁移只运行版本内的正式脚本。本机开发保留原有 Spring SQL 初始化设置。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SqlInitializationProperties.class)
public class DatabaseStartup {
    private final boolean production;
    private final boolean migration;

    /**
     * 生产和迁移必须分开启动，防止部署参数误将服务账号当成升级账号。
     *
     * @param environment Spring 已解析的活动配置，包括环境变量指定的配置
     * @param arguments 原始命令行参数，迁移必须显式传入 --migrate
     */
    public DatabaseStartup(Environment environment, ApplicationArguments arguments) {
        production = environment.matchesProfiles("prod");
        migration = arguments.containsOption("migrate");
        if (production && migration) {
            throw new IllegalStateException("prod 只允许校验，执行 --migrate 时请使用单独的迁移环境");
        }
    }

    /** @return 是否仅验证数据库结构、权限及管理员，不执行初始化写入 */
    public boolean validationOnly() {
        return production;
    }

    /**
     * 注册唯一的脚本执行器，替代 Spring Boot 自动创建的执行器。
     * 生产和迁移都不接受外部配置追加的演示数据脚本。
     *
     * @param source 当前启动命令的目标数据源
     * @param local 本地开发和测试的 SQL 初始化配置
     * @return 租户拦截器创建前使用的数据库初始化器
     */
    @Bean
    public SqlDataSourceScriptDatabaseInitializer aic4jSqlInitializer(DataSource source, SqlInitializationProperties local) {
        if (!production && !migration) return new SqlDataSourceScriptDatabaseInitializer(source, local);
        SqlInitializationProperties settings = new SqlInitializationProperties();
        settings.setMode(production ? DatabaseInitializationMode.NEVER : DatabaseInitializationMode.ALWAYS);
        settings.setEncoding(StandardCharsets.UTF_8);
        // 先补表，再校正旧记忆库的实体比较规则。生产模式为 NEVER，两份脚本都不会执行。
        settings.setSchemaLocations(List.of("classpath:database/mysql/schema.sql",
                "classpath:database/mysql/upgrade_memory_identity.sql"));
        settings.setDataLocations(List.of());
        return new SqlDataSourceScriptDatabaseInitializer(source, settings);
    }
}
