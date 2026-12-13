package org.example.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * Репозиторий для выполнения запросов и работы с базой данных ClickHouse.
 */
@Repository
public class ClickHouseRepository {

    private final JdbcTemplate jdbcTemplate;

    /**
     * Создает новый экземпляр репозитория.
     *
     * @param jdbcTemplate клиент для выполнения JDBC-запросов
     */
    public ClickHouseRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Проверяет существование объекта недвижимости по его идентификатору.
     *
     * @param realtyId идентификатор объекта недвижимости
     * @return true, если объект существует, иначе false
     */
    public boolean realtyExists(Long realtyId) {
        return !jdbcTemplate.query(
                "SELECT id FROM dim_realty_dist WHERE id = ? LIMIT 1",
                (rs, rowNum) -> rs.getLong("id"),
                realtyId
        ).isEmpty();
    }

    /**
     * Проверяет существование собственника по его идентификатору с учетом актуальной версии (FINAL).
     *
     * @param userId идентификатор собственника
     * @return true, если собственник существует, иначе false
     */
    public boolean userExists(Long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count() FROM dim_users_dist FINAL WHERE id = ?", Integer.class, userId);
        return count != null && count > 0;
    }

    /**
     * Проверяет существование счётчика по его идентификатору.
     *
     * @param gaugeId идентификатор счётчика
     * @return true, если счётчик существует, иначе false
     */
    public boolean gaugeExists(Long gaugeId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count() FROM dim_gauges_dist WHERE id = ?", Integer.class, gaugeId);
        return count != null && count > 0;
    }

    /**
     * Проверяет существование тарифа по его идентификатору с учетом актуальной версии (FINAL).
     *
     * @param tariffId идентификатор тарифа
     * @return true, если тариф существует, иначе false
     */
    public boolean tariffExists(Long tariffId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count() FROM dim_tariffs_dist FINAL WHERE id = ?", Integer.class, tariffId);
        return count != null && count > 0;
    }

    /**
     * Возвращает актуальные данные собственника по его идентификатору.
     *
     * @param id идентификатор собственника
     * @return мапа с полями пользователя (id, fio, phone, phone_prev)
     */
    public Map<String, Object> getUser(Long id) {
        String sql = "SELECT id, fio, phone, phone_prev FROM dim_users_dist FINAL WHERE id = ? LIMIT 1";
        return jdbcTemplate.queryForMap(sql, id);
    }

    /**
     * Возвращает данные собственника для последующего обновления.
     *
     * @param id идентификатор собственника
     * @return мапа с полями пользователя и форматированной датой создания
     */
    public Map<String, Object> getUserForUpdate(Long id) {
        String sql = "SELECT id, fio, phone, phone_prev, " +
                "formatDateTime(created_at, '%Y-%m-%d %H:%i:%S') AS created_at " +
                "FROM dim_users_dist FINAL WHERE id = ? LIMIT 1";
        return jdbcTemplate.queryForMap(sql, id);
    }

    /**
     * Вставляет новую версию данных собственника.
     *
     * @param id        идентификатор собственника
     * @param fio       новое ФИО
     * @param phone     новый текущий телефон
     * @param phonePrev предыдущий телефон
     * @param createdAt дата создания исходной записи
     */
    public synchronized void updateUserVersion(Long id, String fio, String phone, String phonePrev, String createdAt) {
        String sql = "INSERT INTO dim_users_dist (id, fio, phone, phone_prev, created_at, updated_at) " +
                "SELECT ?, ?, ?, ?, ?, greatest(now(), (SELECT max(updated_at) FROM dim_users_dist FINAL WHERE id = ?) + INTERVAL 1 SECOND)";
        jdbcTemplate.update(sql, id, fio, phone, phonePrev, createdAt, id);
    }

    /**
     * Возвращает информацию об объекте недвижимости по его идентификатору.
     *
     * @param id идентификатор объекта недвижимости
     * @return мапа с параметрами объекта недвижимости
     */
    public Map<String, Object> getRealty(Long id) {
        String sql = "SELECT id, address, square, type, number, rooms, floor, porch " +
                "FROM dim_realty_dist WHERE id = ? LIMIT 1";
        return jdbcTemplate.queryForMap(sql, id);
    }

    /**
     * Возвращает активную привязку счётчика к объекту недвижимости
     *
     * @param realtyId идентификатор объекта недвижимости
     * @return мапа с данными активного счётчика и версии привязки
     */
    public Map<String, Object> getActiveGaugeBinding(Long realtyId) {
        String sql = "SELECT gauge_id, version, sum(sign) AS s " +
                "FROM fact_gauge_bindings_dist FINAL " +
                "WHERE realty_id = ? GROUP BY gauge_id, version HAVING s > 0 LIMIT 1";
        return jdbcTemplate.queryForMap(sql, realtyId);
    }

    /**
     * Вставляет запись привязки или аннулирования счётчика к объекту.
     *
     * @param gaugeId  идентификатор счётчика
     * @param realtyId идентификатор объекта недвижимости
     * @param sign     знак привязки (1 — установка, -1 — аннулирование)
     * @param version  версия привязки
     */
    public void insertGaugeBinding(Long gaugeId, Long realtyId, int sign, Long version) {
        String sql = "INSERT INTO fact_gauge_bindings_dist (gauge_id, realty_id, created_at, sign, version) " +
                "VALUES (?, ?, now(), ?, ?)";
        jdbcTemplate.update(sql, gaugeId, realtyId, sign, version);
    }

    /**
     * Вставляет показания счётчика за дату.
     *
     * @param realtyId    идентификатор объекта недвижимости
     * @param userId      идентификатор собственника
     * @param tariffId    идентификатор тарифа
     * @param gaugeId     идентификатор счётчика
     * @param readingDate дата передачи показания
     * @param dayKw       показание дневного счётчика (кВт·ч)
     * @param nightKw     показание ночного счётчика (кВт·ч)
     */
    public void insertReading(Long realtyId, Long userId, Long tariffId, Long gaugeId,
                              String readingDate, Integer dayKw, Integer nightKw) {
        String sql = "INSERT INTO fact_meter_readings_dist " +
                "(realty_id, user_id, tariff_id, gauge_id, reading_date, day_kw, night_kw, created_at) " +
                "SELECT ?, ?, ?, ?, ?, ?, ?, greatest(now(), (SELECT max(created_at) FROM fact_meter_readings_dist WHERE realty_id = ? AND gauge_id = ? AND reading_date = ?) + INTERVAL 1 SECOND)";
        jdbcTemplate.update(sql, realtyId, userId, tariffId, gaugeId, readingDate, dayKw, nightKw, realtyId, gaugeId, readingDate);
    }

    /**
     * Возвращает список актуальных показаний приборов учёта за указанный период.
     *
     * @param realtyId идентификатор объекта недвижимости
     * @param dateFrom начальная дата периода
     * @param dateTo   конечная дата периода
     * @return список мап с показаниями по дням
     */
    @SuppressWarnings("rawtypes")
    public List getReadings(Long realtyId, String dateFrom, String dateTo) {
        String sql = """
                SELECT reading_date, user_id, tariff_id, gauge_id, day_kw, night_kw
                FROM fact_meter_readings_dist FINAL
                WHERE realty_id = ?
                  AND reading_date >= ?
                  AND reading_date <= ?
                ORDER BY reading_date ASC
                """;
        return jdbcTemplate.queryForList(sql, realtyId, dateFrom, dateTo);
    }

    /**
     * Возвращает общее количество выставленных счетов для объекта недвижимости.
     *
     * @param realtyId идентификатор объекта недвижимости
     * @return общее количество счетов
     */
    public Long countInvoices(Long realtyId) {
        return jdbcTemplate.queryForObject(
                "SELECT count() FROM fact_invoice_dist WHERE realty_id = ?", Long.class, realtyId);
    }

    /**
     * Возвращает список счетов для объекта недвижимости, отсортированный по дате создания.
     *
     * @param realtyId идентификатор объекта недвижимости
     * @param limit    количество записей на странице
     * @param offset   смещение (сколько записей пропустить)
     * @return список счетов
     */
    public List<Map<String, Object>> getInvoices(Long realtyId, Integer limit, Integer offset) {
        String sql = "SELECT tariff_id, gauge_id, day_kw, night_kw, price, " +
                "toString(deadline) AS deadline, " +
                "formatDateTime(created_at, '%Y-%m-%d %H:%i:%S') AS created_at " +
                "FROM fact_invoice_dist WHERE realty_id = ? " +
                "ORDER BY created_at DESC LIMIT ? OFFSET ?";
        return jdbcTemplate.queryForList(sql, realtyId, limit, offset);
    }

    /**
     * Возвращает версию тарифа, действовавшую на указанную дату и время.
     *
     * @param dateTimeStr дата и время в формате строки
     * @return мапа с параметрами версии тарифа
     */
    public Map<String, Object> getTariffByDate(String dateTimeStr) {
        String sql = "SELECT id, name, price_day_kwph, price_night_kwph, " +
                "formatDateTime(valid_from, '%Y-%m-%d %H:%i:%S') AS valid_from, " +
                "formatDateTime(valid_to, '%Y-%m-%d %H:%i:%S') AS valid_to " +
                "FROM dim_tariffs_dist FINAL " +
                "WHERE valid_from <= ? AND valid_to > ? LIMIT 1";
        return jdbcTemplate.queryForMap(sql, dateTimeStr, dateTimeStr);
    }

    /**
     * Возвращает общее количество платежей объекта недвижимости.
     *
     * @param realtyId идентификатор объекта недвижимости
     * @return общее число платежей, совершённых по данному объекту
     */
    public Long countPayments(Long realtyId) {
        return jdbcTemplate.queryForObject(
                "SELECT count() FROM fact_payments_dist WHERE realty_id = ?", Long.class, realtyId);
    }

    /**
     * Возвращает список платежей объекта недвижимости с поддержкой пагинации,
     * отсортированный по дате совершения платежа
     *
     * @param realtyId идентификатор объекта недвижимости
     * @param limit    максимальное количество записей на странице
     * @param offset   количество записей, которые необходимо пропустить
     * @return список мап платежей
     */
    public List<Map<String, Object>> getPayments(Long realtyId, Integer limit, Integer offset) {
        String sql = """
                SELECT price, invoice_deadline, created_at
                FROM fact_payments_dist
                WHERE realty_id = ?
                ORDER BY created_at DESC,
                         invoice_deadline DESC,
                         price DESC,
                         user_id DESC
                LIMIT ? OFFSET ?
                """;
        return jdbcTemplate.queryForList(sql, realtyId, limit, offset);
    }
}