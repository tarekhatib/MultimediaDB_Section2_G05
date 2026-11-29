package com.mdib.database;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Opens SQLite connections with foreign keys enforced.
 *
 * <p>Repositories call {@link #getConnection()} and close what they get. Inside
 * {@link #inTransaction(SqlWork)} every repository call on the same thread shares one
 * connection, so a workflow that writes several related rows commits or rolls back as a
 * unit without repositories having to pass connections around.
 */
public class DatabaseManager {

    @FunctionalInterface
    public interface SqlWork<T> {
        T run() throws Exception;
    }

    private final Path databasePath;
    private final ThreadLocal<Connection> transaction = new ThreadLocal<>();

    public DatabaseManager() {
        this(Path.of("data", "mdib.db"));
    }

    public DatabaseManager(Path databasePath) {
        this.databasePath = databasePath;
    }

    public Connection getConnection() throws SQLException {
        Connection shared = transaction.get();
        if (shared != null) {
            return nonClosing(shared);
        }
        return open();
    }

    /**
     * Runs {@code work} in one transaction. Nested calls join the outer transaction.
     * Any exception rolls everything back and is rethrown (checked exceptions wrapped in
     * {@link SQLException} unless they already are one).
     */
    public <T> T inTransaction(SqlWork<T> work) throws SQLException {
        if (transaction.get() != null) {
            try {
                return work.run();
            } catch (SQLException | RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new SQLException(e.getMessage(), e);
            }
        }
        try (Connection connection = open()) {
            connection.setAutoCommit(false);
            transaction.set(connection);
            try {
                T result = work.run();
                connection.commit();
                return result;
            } catch (Exception e) {
                connection.rollback();
                if (e instanceof SQLException sql) {
                    throw sql;
                }
                if (e instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new SQLException(e.getMessage(), e);
            } finally {
                transaction.remove();
            }
        }
    }

    private Connection open() throws SQLException {
        try {
            Path absolutePath = databasePath.toAbsolutePath();
            Files.createDirectories(absolutePath.getParent());

            Connection connection = DriverManager.getConnection(
                    "jdbc:sqlite:" + absolutePath
            );

            try (var statement = connection.createStatement()) {
                statement.execute("PRAGMA foreign_keys = ON");
                statement.execute("PRAGMA busy_timeout = 5000");
            }

            return connection;

        } catch (java.io.IOException e) {
            throw new SQLException(
                    "Could not create database directory.", e
            );
        }
    }

    /** Wraps the shared transaction connection so that repositories' close() is a no-op. */
    private static Connection nonClosing(Connection target) {
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getName().equals("close")) {
                return null;
            }
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        };
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, handler);
    }

    public Path getDatabasePath() {
        return databasePath;
    }
}
