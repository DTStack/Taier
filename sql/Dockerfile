# Build with ./sql as the Docker build context.
FROM mysql:8.0

ENV MYSQL_DATABASE=taier

COPY utf8mb4.cnf /etc/mysql/conf.d/utf8mb4.cnf
COPY init.sql /docker-entrypoint-initdb.d/init.sql
