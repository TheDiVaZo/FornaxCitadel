### Встроенные аддоны

#### [WorldGuard](https://worldguard.enginehub.org/en/latest/regions/flags/)

Флаги:
- [`citadel-reinforce`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/integration/worldguard/WorldGuardIntegration.kt#L18-L26) - по умолчанию true. Если true - [владельцу и участникам](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/integration/worldguard/WorldGuardActionValidator.kt#L67-L71) можно укреплять блоки. false - никому нельзя в данном регионе укреплять блоки

#### [PlaceholderAPI](https://wiki.placeholderapi.com/)

| Плейсхолдер | Значение |
|---|---|
| [`%fornaxcitadel_type_name%`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/placeholder/CitadelPlaceholderService.kt#L90-L109) | Отображаемое имя укрепления под прицелом из [`lang.yml`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/resources/lang.yml#L9). |
| [`%fornaxcitadel_reinforced_lvl%`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/placeholder/CitadelPlaceholderService.kt#L73) | Уровень типа [`reinforced`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/resources/config.yml#L108). Доступен без игрока. |
| [`%fornaxcitadel_myaddon:steel_max_health%`](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/modules/placeholder/CitadelPlaceholderService.kt#L72) | Максимальная прочность типа `steel` из аддона `myaddon`. |

Расширение обрабатывает запросы [в основном потоке сервера](https://github.com/TheDiVaZo/FornaxCitadel/blob/master/fornaxcitadel-paper/src/main/java/ru/fornax/fornaxcitadel/paper/integration/placeholderapi/CitadelPlaceholderExpansion.kt#L24).

### Внешние аддоны
#### [WorldEdit](https://worldedit.enginehub.org/en/latest/)

Аддон [`fornaxcitadel-worldedit`](https://github.com/TheDiVaZo/FornaxCitadel/tree/master/fornaxcitadel-worldedit) переносит данные укреплений вместе с блоками при редактировании мира. Для подключения поместите JAR-файл аддона в папку [`plugins`](https://docs.papermc.io/paper/adding-plugins/) сервера Paper рядом с FornaxCitadel и [WorldEdit](https://worldedit.enginehub.org/en/latest/) и перезапустите сервер.