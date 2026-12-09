#!/bin/sh
set -e

if [ -z "$DB_HOST" ]; then
  echo "[Entrypoint] No external DB_HOST provided. Starting lightweight built-in MariaDB on 127.0.0.1:3306..."

  mkdir -p /var/lib/mysql /run/mysqld
  chown -R mysql:mysql /var/lib/mysql /run/mysqld

  if [ ! -d "/var/lib/mysql/mysql" ]; then
    mariadb-install-db --user=mysql --datadir=/var/lib/mysql >/dev/null
  fi

  mariadbd --user=mysql \
    --datadir=/var/lib/mysql \
    --skip-networking=0 \
    --bind-address=127.0.0.1 \
    --port=3306 \
    --socket=/run/mysqld/mysqld.sock \
    --innodb-buffer-pool-size=24M \
    --key-buffer-size=4M \
    --max-connections=25 \
    --performance-schema=OFF \
    --skip-name-resolve &

  # Wait up to 30s for MariaDB Unix socket to become ready
  i=0
  while ! mariadb-admin --socket=/run/mysqld/mysqld.sock ping --silent 2>/dev/null; do
    i=$((i + 1))
    if [ "$i" -ge 30 ]; then
      echo "[Entrypoint] MariaDB socket failed to start within 30s"
      exit 1
    fi
    sleep 1
  done

  # Create TCP user compatible with mysql-connector-j 8.4
  mariadb --socket=/run/mysqld/mysqld.sock -u root <<'SQL'
CREATE USER IF NOT EXISTS 'smartmovie'@'127.0.0.1' IDENTIFIED VIA mysql_native_password USING PASSWORD('smartmovie123');
CREATE USER IF NOT EXISTS 'smartmovie'@'localhost' IDENTIFIED VIA mysql_native_password USING PASSWORD('smartmovie123');
CREATE USER IF NOT EXISTS 'smartmovie'@'%' IDENTIFIED VIA mysql_native_password USING PASSWORD('smartmovie123');
GRANT ALL PRIVILEGES ON *.* TO 'smartmovie'@'127.0.0.1' WITH GRANT OPTION;
GRANT ALL PRIVILEGES ON *.* TO 'smartmovie'@'localhost' WITH GRANT OPTION;
GRANT ALL PRIVILEGES ON *.* TO 'smartmovie'@'%' WITH GRANT OPTION;
FLUSH PRIVILEGES;
SQL

  # Verify TCP 127.0.0.1:3306 connection succeeds
  mariadb-admin --protocol=tcp --host=127.0.0.1 --port=3306 -usmartmovie -psmartmovie123 ping --silent

  export DB_HOST=127.0.0.1
  export DB_PORT=3306
  export DB_NAME=movie_ticket_db
  export DB_USER=smartmovie
  export DB_PASSWORD=smartmovie123
  export DB_SSL=false
  echo "[Entrypoint] Built-in MariaDB ready."
else
  echo "[Entrypoint] Using external MySQL host: $DB_HOST:${DB_PORT:-3306}"
fi

exec java -Xms32m -Xmx160m -XX:MaxMetaspaceSize=64m -Djava.awt.headless=true -cp "build:libraries/*" WebServer
