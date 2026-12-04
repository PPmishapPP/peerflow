# Tasks

## 1. Подготовка и страховка

- [x] 1.1 Снять текущее состояние: `sshd -T` (действующие значения с учётом
  `Include`), содержимое `sshd_config.d`, статус `ssh.socket` и `ssh.service`.
- [x] 1.2 Убедиться, что вход по ключу работает для `root` и для `deploy` —
  до изменений, чтобы было с чем сравнивать.
- [x] 1.3 Сделать бэкап `/etc/ssh/sshd_config` и `/etc/ssh/sshd_config.d` в
  `/root/ssh-harden-backup/`.

## 2. Запрет пароля

- [x] 2.1 Создать `/etc/ssh/sshd_config.d/10-peerflow-hardening.conf`:
  `PasswordAuthentication no`, `KbdInteractiveAuthentication no`,
  `PermitRootLogin prohibit-password`.
- [x] 2.2 Проверить синтаксис `sshd -t` и перезагрузить `sshd` (не restart —
  не рвать живые сессии).
- [x] 2.3 Убедиться, что `sshd -T` показывает `passwordauthentication no` и
  `permitrootlogin without-password`, то есть наш файл выиграл у
  `50-cloud-init.conf`.
- [x] 2.4 Проверить вход обоими ключами (администратор и `deploy`).
- [x] 2.5 Проверить, что пароль действительно отклоняется: подключение с
  `PreferredAuthentications=password PubkeyAuthentication=no` даёт
  `Permission denied (publickey)`.
- [x] 2.6 Снять страховочный таймер (`/root/.ssh-harden-ok`), только после
  успешной проверки 2.4.

## 3. fail2ban

- [x] 3.1 Установить `fail2ban` из репозитория Ubuntu (1.0.2).
- [x] 3.2 Настроить `/etc/fail2ban/jail.d/peerflow-sshd.local`: `enabled`,
  `backend = systemd`, `maxretry = 5`, `findtime = 10m`, `bantime = 1h`,
  `ignoreip` только loopback.
- [x] 3.3 `fail2ban-client -t` — конфигурация валидна; перезапустить службу.
- [x] 3.4 Проверить, что служба читает именно наши значения (`bantime = 3600`,
  `maxretry = 5`), и что она в автозапуске.
- [x] 3.5 Проверить бан и разбан на тестовом адресе: правило `nftables`
  появляется и исчезает.
- [x] 3.6 Убедиться, что после запрета пароля фильтр продолжает ловить попытки
  (`Invalid user …`, `Connection closed … [preauth]`).

## 4. Проверка, что стенд не пострадал

- [x] 4.1 Health изнутри `UP`, снаружи `/` = 200, `/api/proposals` = 401.
- [x] 4.2 Контейнеры на прежнем образе, автодеплой не затронут.
- [x] 4.3 Убедиться, что `ufw` выключен, а `iptables INPUT` в состоянии
  `ACCEPT` — фаервол не менялся.

## 5. Документация

- [x] 5.1 `docs/architecture.md`: раздел про доступ к хосту — файл политики,
  порядок `Include`, `fail2ban`.
- [x] 5.2 `backend/deploy/README.md`: раздел «Доступ к серверу по SSH» с
  проверкой и снятием бана.
- [x] 5.3 `openspec validate ssh-access-hardening --strict` — без ошибок.

## 6. Закрытие

- [ ] 6.1 Прогнать `openspec validate --all --strict`.
- [ ] 6.2 Влить change (PR в `master`), дождаться зелёного CI и деплоя.
- [ ] 6.3 Заархивировать change, дельта `BR-ENV-5` и `BR-ENV-6` уезжает в
  `openspec/specs/product-baseline/spec.md`.
