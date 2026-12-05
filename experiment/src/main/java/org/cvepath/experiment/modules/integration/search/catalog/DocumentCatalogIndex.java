package org.cvepath.experiment.modules.integration.search.catalog;

import java.util.List;
import java.util.Map;

import jakarta.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.stereotype.Component;

@Component
public class DocumentCatalogIndex {

    private static final Logger logger = LoggerFactory.getLogger(DocumentCatalogIndex.class);

    private final SimpleVectorStore vectorStore;

    public DocumentCatalogIndex(SimpleVectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    @PostConstruct
    public void indexDemoCatalog() {
        List<Document> catalog = demoCatalog();
        vectorStore.add(catalog);
        logger.info("Семантический индекс каталога инициализирован: {} документов", catalog.size());
    }

    private static List<Document> demoCatalog() {
        return List.of(
                catalogDocument(
                        "doc-contract-001",
                        "Договор поставки промышленного оборудования. Поставщик обязуется передать заказчику "
                                + "станки и комплектующие партиями в течение года. Оплата производится по факту приёмки "
                                + "каждой партии, споры рассматриваются в арбитражном суде.",
                        "contract", "legal", "ru", "archive"),
                catalogDocument(
                        "doc-contract-002",
                        "Договор поставки канцелярских товаров для офиса. Поставщик передаёт бумагу, картриджи "
                                + "и расходные материалы ежемесячно по согласованному графику. Цена фиксируется "
                                + "на календарный год.",
                        "contract", "procurement", "ru", "crm"),
                catalogDocument(
                        "doc-act-001",
                        "Акт выполненных работ по монтажу оборудования. Подрядчик выполнил монтаж и пусконаладку "
                                + "в соответствии с техническим заданием, заказчик претензий к объёму и качеству "
                                + "не имеет.",
                        "act", "operations", "ru", "archive"),
                catalogDocument(
                        "doc-invoice-001",
                        "Счёт на оплату услуг связи за первый квартал. В сумму включены аренда каналов, "
                                + "обслуживание АТС и трафик. Оплата должна поступить в течение десяти банковских "
                                + "дней.",
                        "invoice", "finance", "ru", "erp"),
                catalogDocument(
                        "doc-regulation-001",
                        "Внутренний регламент документооборота. Определяет порядок регистрации входящих "
                                + "и исходящих документов, сроки согласования и ответственных за архив. "
                                + "Обязателен для всех подразделений компании.",
                        "regulation", "legal", "ru", "archive"),
                catalogDocument(
                        "doc-manual-001",
                        "Техническая инструкция по эксплуатации серверного оборудования. Описывает порядок "
                                + "запуска, планового обслуживания и замены дисков, а также действия "
                                + "при сбоях питания.",
                        "manual", "it", "en", "confluence"));
    }

    private static Document catalogDocument(String id, String text, String category, String department,
            String language, String sourceSystem) {
        return Document.builder()
                .id(id)
                .text(text)
                .metadata(Map.of(
                        "category", category,
                        "department", department,
                        "language", language,
                        "sourceSystem", sourceSystem))
                .build();
    }
}
