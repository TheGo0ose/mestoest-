-- Development and Demo Seed Data for TableMint (Aligned with Frontend Mock Catalog)
-- Moderator: moderator@tablemint.local / Password123!
-- Owner:     owner1@tablemint.local / Password123!
-- Customer:  customer1@tablemint.local / Password123!

INSERT INTO app_user (id, email, password_hash, display_name, phone, role, locale, status, must_change_password, consent_version, consent_at)
VALUES 
('11111111-1111-1111-1111-111111111111', 'moderator@tablemint.local', crypt('Password123!', gen_salt('bf', 10)), 'Алина Орлова', '+996555000001', 'MODERATOR', 'ru', 'ACTIVE', false, '1.0', now()),
('22222222-2222-2222-2222-222222222222', 'owner1@tablemint.local', crypt('Password123!', gen_salt('bf', 10)), 'Айбек Садыков', '+996555000002', 'OWNER', 'ru', 'ACTIVE', false, '1.0', now()),
('22222222-2222-2222-2222-222222222223', 'owner2@tablemint.local', crypt('Password123!', gen_salt('bf', 10)), 'Мира Асанова', '+996555000004', 'OWNER', 'ru', 'ACTIVE', false, '1.0', now()),
('33333333-3333-3333-3333-333333333333', 'customer1@tablemint.local', crypt('Password123!', gen_salt('bf', 10)), 'Яна Мирова', '+996555000003', 'CUSTOMER', 'ru', 'ACTIVE', false, '1.0', now())
ON CONFLICT (lower(email)) DO UPDATE SET password_hash = EXCLUDED.password_hash;

-- Seed Restaurants (matching frontend catalog cards & images)
INSERT INTO restaurant (id, owner_id, name, city, description, about, address, phone, image, time_zone, status, sitting_minutes, slot_minutes, min_lead_minutes, max_advance_days)
VALUES 
(
    'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
    '22222222-2222-2222-2222-222222222222',
    'Мята и свет',
    'Бишкек',
    'Современная кухня · Светлый зал',
    'Светлое место для неспешного обеда и тёплых встреч. Знакомые вкусы в современном прочтении, сезонные овощи и домашние десерты.',
    'ул. Токтогула, 120',
    '+996 312 123 456',
    '/images/restaurant-1.jpg',
    'Asia/Bishkek',
    'PUBLISHED',
    120, 30, 60, 60
),
(
    'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab',
    '22222222-2222-2222-2222-222222222223',
    'Тихий двор',
    'Ош',
    'Восточная кухня · Зелёный дворик',
    'Уютный дворик с восточной кухней для семейных обедов.',
    'ул. Ленина, 5',
    '+996 322 000 102',
    '/images/restaurant-2.jpg',
    'Asia/Bishkek',
    'PUBLISHED',
    120, 30, 60, 60
)
ON CONFLICT (id) DO UPDATE SET
    name = EXCLUDED.name,
    city = EXCLUDED.city,
    description = EXCLUDED.description,
    about = EXCLUDED.about,
    address = EXCLUDED.address,
    image = EXCLUDED.image;

-- Seed Opening Hours (Monday - Sunday: 10:00 to 23:00)
INSERT INTO opening_hours (restaurant_id, day_of_week, opens_at, closes_at)
VALUES 
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 1, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 2, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 3, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 4, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 5, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 6, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 7, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 1, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 2, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 3, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 4, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 5, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 6, '10:00:00', '23:00:00'),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 7, '10:00:00', '23:00:00')
ON CONFLICT (restaurant_id, day_of_week) DO NOTHING;

-- Seed Dining Tables
INSERT INTO dining_table (restaurant_id, label, seats, active)
VALUES 
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Столик 1', 2, true),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Столик 2', 4, true),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Столик 3', 4, true),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Столик 4', 6, true),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 'Столик 1', 4, true),
('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 'Столик 2', 6, true)
ON CONFLICT (restaurant_id, label) DO NOTHING;

-- Seed Menu Sections
INSERT INTO menu_section (id, restaurant_id, name, position)
VALUES 
('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Горячие блюда', 1),
('cccccccc-cccc-cccc-cccc-cccccccccccc', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'Напитки', 2),
('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbc', 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaab', 'Восточная кухня', 1)
ON CONFLICT (id) DO NOTHING;

-- Seed Menu Items (idempotent with explicit UUIDs)
INSERT INTO menu_item (id, section_id, name, description, price_amount, currency, available, position)
VALUES 
('dddddddd-dddd-dddd-dddd-ddddddddddd1', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'Фирменный стейк', 'Сочный рибай с запеченными овощами', 1450.00, 'KGS', true, 1),
('dddddddd-dddd-dddd-dddd-ddddddddddd2', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'Форель с овощами', 'Запечённое филе, сезонные овощи и лимон', 780.00, 'KGS', true, 2),
('dddddddd-dddd-dddd-dddd-ddddddddddd3', 'cccccccc-cccc-cccc-cccc-cccccccccccc', 'Горный чай с травами', 'Чайник ароматного чая с чабрецом и мятой', 280.00, 'KGS', true, 1),
('dddddddd-dddd-dddd-dddd-ddddddddddd4', 'cccccccc-cccc-cccc-cccc-cccccccccccc', 'Домашний лимонад', 'Лимон, апельсин и свежая мята · 400 мл', 220.00, 'KGS', true, 2),
('dddddddd-dddd-dddd-dddd-ddddddddddd5', 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbc', 'Плов узгенский', 'Ароматный плов из узгенского риса с бараниной', 650.00, 'KGS', true, 1)
ON CONFLICT (id) DO NOTHING;
