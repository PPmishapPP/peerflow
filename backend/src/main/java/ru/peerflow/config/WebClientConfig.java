package ru.peerflow.config;

import java.io.IOException;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Раздача веб-клиента ({@code BR-WEB-1}, {@code BR-CLIENT-1},
 * {@code BR-PRIV-1}).
 *
 * <p>Собранный клиент лежит в {@code static/} образа сервера, поэтому адрес
 * приложения и адрес API совпадают: браузеру не нужен CORS, а токен не
 * путешествует между доменами.
 *
 * <p>Клиент — SPA с собственным роутером, поэтому прямой заход на
 * {@code /proposals/{id}} после перезагрузки страницы должен отдавать тот же
 * {@code index.html}, а не {@code 404}. Фолбэк срабатывает только для путей
 * без расширения: файл с точкой ({@code .js}, {@code .css}, {@code .png}) —
 * это ресурс, и подменять его оболочкой нельзя. Пути {@code /api/**} и
 * {@code /actuator/**} в фолбэк не попадают никогда: это не клиент, а API.
 *
 * <p>Обработчик стоит сразу после контроллеров, но раньше встроенной раздачи
 * статики Spring Boot: иначе на одних путях отвечал бы он, а на других —
 * встроенный, и поведение зависело бы от порядка регистрации.
 */
@Configuration
public class WebClientConfig implements WebMvcConfigurer {

    /** Каталог собранного клиента внутри classpath. */
    static final String STATIC_LOCATION = "classpath:/static/";

    /** Оболочка, которую отдаём на пути клиентского роутера. */
    static final String INDEX_PAGE = "index.html";

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.setOrder(Ordered.LOWEST_PRECEDENCE - 100);
        registry.addResourceHandler("/**")
                .addResourceLocations(STATIC_LOCATION)
                .resourceChain(true)
                .addResolver(new SpaResourceResolver());
    }

    /**
     * Отдаёт файл, если он есть, иначе — оболочку для путей роутера.
     *
     * <p>Сначала работает обычный поиск ресурса: он же проверяет путь на
     * выход за пределы каталога. Фолбэк включается только после «не найдено»
     * и только там, где ответом действительно должен быть клиент.
     */
    static final class SpaResourceResolver extends PathResourceResolver {

        @Override
        protected Resource getResource(String resourcePath, Resource location) throws IOException {
            if (resourcePath.isEmpty()) {
                return indexPage(location);
            }
            Resource resource = super.getResource(resourcePath, location);
            if (resource != null) {
                return resource;
            }
            return isClientRoute(resourcePath) ? indexPage(location) : null;
        }

        private static Resource indexPage(Resource location) throws IOException {
            Resource index = location.createRelative(INDEX_PAGE);
            return index.exists() && index.isReadable() ? index : null;
        }

        /**
         * Путь принадлежит клиентскому роутеру, а не API и не файлу.
         *
         * @param resourcePath путь внутри статики без ведущего слэша
         * @return {@code true}, если ответом должна быть оболочка
         */
        private static boolean isClientRoute(String resourcePath) {
            if (resourcePath.equals("api") || resourcePath.startsWith("api/")) {
                return false;
            }
            if (resourcePath.equals("actuator") || resourcePath.startsWith("actuator/")) {
                return false;
            }
            // Файл с расширением — ресурс; если его нет, это честный 404,
            // а не повод отдать HTML вместо картинки.
            String segment = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
            return !segment.contains(".");
        }
    }
}
