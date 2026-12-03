package org.cvepath.experiment.modules.integration.legacy.persistence;

import java.util.List;

import org.cvepath.experiment.modules.integration.legacy.domain.LegacyDocumentRecord;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.Transaction;
import org.springframework.stereotype.Component;

@Component
public class LegacyDocumentRecordRepository {

    private final SessionFactory sessionFactory;

    public LegacyDocumentRecordRepository(LegacyHibernateBootstrap bootstrap) {
        this.sessionFactory = bootstrap.getSessionFactory();
    }

    public void save(LegacyDocumentRecord record) {
        try (Session session = sessionFactory.openSession()) {
            Transaction transaction = session.beginTransaction();
            try {
                session.save(record);
                transaction.commit();
            } catch (RuntimeException e) {
                transaction.rollback();
                throw e;
            }
        }
    }

    public List<LegacyDocumentRecord> findAll() {
        try (Session session = sessionFactory.openSession()) {
            return session.createQuery("select r from LegacyDocumentRecord r order by r.id", LegacyDocumentRecord.class)
                    .getResultList();
        }
    }

    public List<LegacyDocumentRecord> findBySource(String sourceSystem) {
        try (Session session = sessionFactory.openSession()) {
            return session.createQuery(
                            "select r from LegacyDocumentRecord r where r.sourceSystem = :source order by r.id",
                            LegacyDocumentRecord.class)
                    .setParameter("source", sourceSystem)
                    .getResultList();
        }
    }

    public int deleteBySourceSystem(String sourceSystem) {
        try (Session session = sessionFactory.openSession()) {
            Transaction transaction = session.beginTransaction();
            try {
                int deleted = session
                        .createQuery("delete from LegacyDocumentRecord r where r.sourceSystem = :source")
                        .setParameter("source", sourceSystem)
                        .executeUpdate();
                transaction.commit();
                return deleted;
            } catch (RuntimeException e) {
                transaction.rollback();
                throw e;
            }
        }
    }
}
