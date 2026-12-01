import type { Restaurant } from '@/mocks/restaurants';

export type AssistantReply = {
  paragraphs: string[];
  recommendations: Restaurant[];
  suggestedSearch?: string;
};

type TopicRule = {
  keywords: string[];
  itemKeywords: string[];
  ruWithItems: [string, string];
  ruEmpty: [string, string];
  enWithItems: [string, string];
  enEmpty: [string, string];
  searchTerm?: { ru: string; en: string };
};

const TOPIC_RULES: TopicRule[] = [
  {
    keywords: ['рамен', 'ramen', 'лапш', 'noodle', 'суп', 'япон', 'бульон'],
    itemKeywords: ['рамен', 'ramen', 'восточ', 'азиат', 'суп'],
    ruWithItems: [
      'Отличный выбор! Прямого рамен-бара в каталоге пока нет, но тёплые и сытные блюда легко найти в заведениях ниже.',
      'Уточните город или количество гостей — подскажу, на какой вариант лучше обратить внимание.',
    ],
    ruEmpty: [
      'Отличный выбор! Насыщенный рамен на горячем бульоне или азиатская лапша отлично подойдут для уютного обеда или ужина.',
      'Для пряных восточных блюд обратите внимание на «Тихий двор» (Ош), а для современного ужина — на «Мята и свет» (Бишкек). Сколько гостей планируете и в каком городе?',
    ],
    enWithItems: [
      'Great craving! There is no dedicated ramen bar in the catalog yet, but cozy spots with warm comfort dishes are ready below.',
      'Let me know your preferred city or party size and I will narrow it down.',
    ],
    enEmpty: [
      'Great craving! Hot ramen or rich noodle bowls are a wonderful choice for lunch or a cozy evening.',
      'For warm Eastern spices look at «Тихий двор» (Osh), or «Мята и свет» (Bishkek) for a relaxed modern dinner. Which city and party size would you like?',
    ],
  },
  {
    keywords: ['азиат', 'asian', 'восток', 'восточ', 'eastern', 'плов', 'суши', 'рол', 'вок'],
    itemKeywords: ['восточ', 'азиат', 'плов'],
    ruWithItems: [
      'Из азиатского и восточного направления подойдут заведения с тёплой кухней и уютной посадкой.',
      'Выберите карточку ниже, чтобы открыть меню и свободные слоты, или примените фильтр в списке.',
    ],
    ruEmpty: [
      'Для азиатской и восточной кухни отлично подойдут места с горячими блюдами, пряностями и спокойной атмосферой для компании.',
      'Могу порекомендовать «Тихий двор» (восточная кухня, зелёный дворик) или подобрать уютный зал в Бишкеке. Что ближе — рамен, вок или семейный ужин?',
    ],
    enWithItems: [
      'For Asian and Eastern flavors, here are the closest matches with warm hospitality and cozy seating.',
      'Open any venue below to view its menu and time slots, or filter the catalog.',
    ],
    enEmpty: [
      'For Asian and Eastern cuisine, look for warm dishes, rich spices, and comfortable seating for a group.',
      'I recommend «Тихий двор» for Eastern flavors, or tell me whether you prefer ramen, wok, or a quiet dinner in Bishkek.',
    ],
    searchTerm: { ru: 'Восточная', en: 'Ош' },
  },
  {
    keywords: ['кофе', 'coffee', 'десерт', 'dessert', 'чай', 'tea', 'террас', 'terrace', 'завтрак'],
    itemKeywords: ['кофе', 'десерт', 'террас', 'coffee', 'dessert'],
    ruWithItems: [
      'Для кофе и десертов отлично подойдёт спокойное место с уютной террасой и свежей выпечкой.',
      'Нажмите на вариант ниже, чтобы посмотреть меню и выбрать удобное время.',
    ],
    ruEmpty: [
      'Для кофе-брейка и десертов идеально подойдёт «Кофейная гавань» с террасой, свежеобжаренным кофе и домашними тортами.',
      'Если вы в Бишкеке, для чая и десертов также отлично подойдёт «Мята и свет». На какое время планируете визит?',
    ],
    enWithItems: [
      'For coffee and desserts, a calm spot with a terrace and homemade sweets fits best.',
      'Select a venue below to explore its menu and book a table.',
    ],
    enEmpty: [
      'For coffee and desserts, «Кофейная гавань» is a cozy fit with fresh-roasted coffee, homemade desserts, and a terrace.',
      'If you are in Bishkek, «Мята и свет» also serves herbal teas and desserts. What time are you planning to visit?',
    ],
    searchTerm: { ru: 'Кофе', en: 'Каракол' },
  },
  {
    keywords: ['вегет', 'веган', 'vegetar', 'vegan', 'салат', 'овощ', 'salad', 'легк'],
    itemKeywords: ['вегетариан', 'салат', 'овощ', 'vegetarian'],
    ruWithItems: [
      'Подобрал вариант с акцентом на сезонные овощи, свежие салаты и травяные напитки.',
      'Откройте карточку ниже или уточните удобный город и время.',
    ],
    ruEmpty: [
      'Для лёгких блюд и вегетарианского меню отлично подойдёт «Зелёный уголок» в Бишкеке — сезонные овощи, салаты и травяные сборы.',
      'Подсказать варианты столиков на двоих или для компании?',
    ],
    enWithItems: [
      'Here is a great match focused on seasonal vegetables, fresh salads, and herbal infusions.',
      'Open a card below or tell me your preferred city and time.',
    ],
    enEmpty: [
      'For fresh vegetarian dishes, «Зелёный уголок» in Bishkek specializes in seasonal salads and herbal infusions.',
      'Would you like a table for two or a larger group?',
    ],
    searchTerm: { ru: 'Вегетариан', en: 'Бишкек' },
  },
];

function matchRestaurants(items: Restaurant[], keywords: string[]): Restaurant[] {
  return items.filter((r) => {
    const haystack = `${r.name} ${r.city} ${r.description} ${r.about}`.toLowerCase();
    return keywords.some((kw) => haystack.includes(kw));
  });
}

function tokenizeQuery(text: string): string[] {
  return text
    .toLowerCase()
    .split(/[\s,.;!?]+/)
    .map((w) => w.trim())
    .filter((w) => w.length >= 3);
}

/**
 * Генерирует ответ чат-помощника и подборку ресторанов из каталога для вёрстки на клиенте.
 */
export function buildAssistantReply(
  userText: string,
  items: Restaurant[],
  locale: string,
): AssistantReply {
  const isEn = locale === 'en';
  const normalized = userText.trim().toLowerCase();

  if (/^(привет|здравствуй|хай|добрый|hello|hi|hey)\b/.test(normalized)) {
    const featured = items.slice(0, 2);
    return {
      paragraphs: isEn
        ? [
            'Hello! Tell me what you are in the mood for today — Asian cuisine, ramen, coffee with desserts, or a quiet dinner.',
            featured.length > 0
              ? 'Here are a couple of popular places you can open right away.'
              : 'Pick a quick prompt below or name your city and favorite dishes.',
          ]
        : [
            'Здравствуйте! Подскажите, что хочется сегодня — азиатскую кухню, рамен, кофе с десертами или спокойный ужин.',
            featured.length > 0
              ? 'Собрал пару популярных заведений, к которым можно перейти прямо сейчас.'
              : 'Выберите подсказку ниже или напишите город и желаемые блюда.',
          ],
      recommendations: featured,
    };
  }

  for (const rule of TOPIC_RULES) {
    if (rule.keywords.some((kw) => normalized.includes(kw))) {
      const matched = matchRestaurants(items, rule.itemKeywords);
      const recommendations = matched.length > 0 ? matched : items.slice(0, 2);
      const paragraphs =
        recommendations.length > 0
          ? isEn
            ? rule.enWithItems
            : rule.ruWithItems
          : isEn
            ? rule.enEmpty
            : rule.ruEmpty;

      return {
        paragraphs,
        recommendations,
        suggestedSearch:
          matched.length > 0 && rule.searchTerm
            ? isEn
              ? rule.searchTerm.en
              : rule.searchTerm.ru
            : undefined,
      };
    }
  }

  const tokens = tokenizeQuery(normalized);
  const directMatches = tokens.length > 0 ? matchRestaurants(items, tokens) : [];
  if (directMatches.length > 0) {
    return {
      paragraphs: isEn
        ? [
            `Found ${directMatches.length} matching place(s) for «${userText.trim()}».`,
            'Open any option below to inspect its menu and pick a 30-minute slot.',
          ]
        : [
            `Нашёл подходящие варианты по запросу «${userText.trim()}» (${directMatches.length}).`,
            'Откройте заведение ниже, чтобы посмотреть меню и свободное время.',
          ],
      recommendations: directMatches.slice(0, 3),
      suggestedSearch: directMatches[0]?.city || directMatches[0]?.name,
    };
  }

  const fallback = items.slice(0, 2);
  return {
    paragraphs: isEn
      ? [
          `Got it: «${userText.trim()}».`,
          fallback.length > 0
            ? 'Here are great places from the catalog you can explore right now, or ask me about ramen, Asian cuisine, or coffee.'
            : 'I can recommend places by cuisine, dish, or mood — try asking about «Asian restaurant», «Ramen», or a dinner in Bishkek.',
        ]
      : [
          `Понял вас: «${userText.trim()}».`,
          fallback.length > 0
            ? 'Вот подходящие заведения из каталога — либо уточните кухню, блюдо или город.'
            : 'Могу подсказать заведение по кухне, блюду или настроению — например, спросите про «Азиатский ресторан», «Рамен» или ужин в Бишкеке.',
        ],
    recommendations: fallback,
  };
}
