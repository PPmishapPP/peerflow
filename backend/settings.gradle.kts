// Зеркало Maven Central первым репозиторием: GitHub-раннеры выходят из общих
// egress-IP, и Sonatype отвечает им 429 Too Many Requests. Это отказ, а не
// медленная сеть — повтор и кеш его не лечат. mavenCentral() оставлен
// запасным путём на случай недоступности зеркала.
//
// Целостность проверена: sha1 артефактов на зеркале и на централи совпадают.
pluginManagement {
    repositories {
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "peerflow-backend"
