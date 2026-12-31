package com.aic4j.config;

import com.aic4j.service.impl.access.ConsoleAuthServiceImpl;
import com.aic4j.service.impl.access.PermissionServiceImpl;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Import;

/**
 * --migrate 使用的独立启动源，只导入数据库升级、权限目录和管理员初始化。
 * <p>
 * 这里刻意不启用组件扫描与调度，不创建图、Redisson 客户端、HTTP 服务或后台任务。
 * 此类只由命令行显式加载，常规服务通过自己的组件扫描装配。
 */
@EnableAutoConfiguration
@MapperScan("com.aic4j.mapper")
@Import({DatabaseStartup.class, TenantMybatisConfig.class, PermissionServiceImpl.class, ConsoleAuthServiceImpl.class})
public class DatabaseMigration {}
