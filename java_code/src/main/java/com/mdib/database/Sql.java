package com.mdib.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;

/** Small JDBC helpers shared by the repositories. */
final class Sql {

    private Sql() {
    }

    static void bind(PreparedStatement statement, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object p = params[i];
            int index = i + 1;
            if (p == null) {
                statement.setNull(index, Types.NULL);
            } else if (p instanceof Long l) {
                statement.setLong(index, l);
            } else if (p instanceof Integer n) {
                statement.setInt(index, n);
            } else if (p instanceof Double d) {
                statement.setDouble(index, d);
            } else if (p instanceof Boolean b) {
                statement.setInt(index, b ? 1 : 0);
            } else {
                statement.setString(index, p.toString());
            }
        }
    }

    /** Generated key of the last insert, falling back to SQLite's last_insert_rowid(). */
    static long generatedId(Connection connection, PreparedStatement statement) throws SQLException {
        try (ResultSet keys = statement.getGeneratedKeys()) {
            if (keys.next()) {
                return keys.getLong(1);
            }
        }
        try (Statement fallback = connection.createStatement();
             ResultSet result = fallback.executeQuery("SELECT last_insert_rowid()")) {
            if (result.next()) {
                return result.getLong(1);
            }
        }
        throw new SQLException("Could not retrieve the inserted row ID.");
    }

    static long insert(DatabaseManager db, String sql, Object... params) throws SQLException {
        try (Connection connection = db.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(statement, params);
            statement.executeUpdate();
            return generatedId(connection, statement);
        }
    }

    static int update(DatabaseManager db, String sql, Object... params) throws SQLException {
        try (Connection connection = db.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            return statement.executeUpdate();
        }
    }

    static int count(DatabaseManager db, String sql, Object... params) throws SQLException {
        try (Connection connection = db.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long v = rs.getLong(column);
        return rs.wasNull() ? null : v;
    }
}
