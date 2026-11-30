-- Flyway Migration V2__align_frontend_fields.sql
-- Adds frontend-aligned fields (city, about, image) to restaurant table

ALTER TABLE restaurant
    ADD COLUMN city VARCHAR(128) NOT NULL DEFAULT 'Бишкек',
    ADD COLUMN about TEXT,
    ADD COLUMN image VARCHAR(512);

CREATE INDEX idx_restaurant_city ON restaurant (city);
