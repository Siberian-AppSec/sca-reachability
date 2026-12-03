package org.cvepath.experiment.modules.integration.legacy.persistence;

import jakarta.annotation.PreDestroy;

import org.cvepath.experiment.modules.integration.legacy.domain.LegacyDocumentAttachment;
import org.cvepath.experiment.modules.integration.legacy.domain.LegacyDocumentRecord;
import org.hibernate.SessionFactory;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.dialect.H2Dialect;
import org.hibernate.engine.config.spi.ConfigurationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LegacyHibernateBootstrap {

    private static final Logger logger = LoggerFactory.getLogger(LegacyHibernateBootstrap.class);

    private static final String DATABASE_URL = "jdbc:h2:file:./data/legacy-hibernate";

    private final StandardServiceRegistry serviceRegistry;
    private final SessionFactory sessionFactory;

    public LegacyHibernateBootstrap() {
        this.serviceRegistry = new StandardServiceRegistryBuilder()
                .applySetting(AvailableSettings.DRIVER, "org.h2.Driver")
                .applySetting(AvailableSettings.URL, DATABASE_URL)
                .applySetting(AvailableSettings.USER, "sa")
                .applySetting(AvailableSettings.PASS, "")
                .applySetting(AvailableSettings.DIALECT, H2Dialect.class.getName())
                .applySetting(AvailableSettings.HBM2DDL_AUTO, "update")
                .applySetting(AvailableSettings.SHOW_SQL, true)
                .applySetting(AvailableSettings.FORMAT_SQL, false)
                .applySetting(AvailableSettings.HQL_BULK_ID_STRATEGY,
                        "org.hibernate.hql.spi.id.inline.InlineIdsOrClauseBulkIdStrategy")
                .build();
        try {
            Metadata metadata = new MetadataSources(serviceRegistry)
                    .addAnnotatedClass(LegacyDocumentRecord.class)
                    .addAnnotatedClass(LegacyDocumentAttachment.class)
                    .buildMetadata();
            this.sessionFactory = metadata.getSessionFactoryBuilder().build();
        } catch (RuntimeException e) {
            StandardServiceRegistryBuilder.destroy(serviceRegistry);
            throw e;
        }
        Object activeStrategy = serviceRegistry.getService(ConfigurationService.class)
                .getSettings()
                .get(AvailableSettings.HQL_BULK_ID_STRATEGY);
        logger.info("Инициализирована SessionFactory модуля legacy-импорта: Hibernate {}, БД {}, активная стратегия bulk_id: {}",
                sessionFactory.getClass().getPackage().getImplementationVersion(),
                DATABASE_URL,
                activeStrategy);
    }

    public SessionFactory getSessionFactory() {
        return sessionFactory;
    }

    @PreDestroy
    public void close() {
        sessionFactory.close();
        StandardServiceRegistryBuilder.destroy(serviceRegistry);
    }
}
