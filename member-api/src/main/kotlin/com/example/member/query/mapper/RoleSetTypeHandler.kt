package com.example.member.query.mapper

import com.example.member.command.domain.Role
import org.apache.ibatis.type.BaseTypeHandler
import org.apache.ibatis.type.JdbcType
import java.sql.CallableStatement
import java.sql.PreparedStatement
import java.sql.ResultSet

/** PostgreSQL varchar[] ↔ Set<Role> */
class RoleSetTypeHandler : BaseTypeHandler<Set<Role>>() {

    override fun setNonNullParameter(ps: PreparedStatement, i: Int, parameter: Set<Role>, jdbcType: JdbcType?) {
        val names = parameter.map { it.name }.sorted().toTypedArray()
        ps.setArray(i, ps.connection.createArrayOf("varchar", names))
    }

    override fun getNullableResult(rs: ResultSet, columnName: String): Set<Role>? = toRoles(rs.getArray(columnName))

    override fun getNullableResult(rs: ResultSet, columnIndex: Int): Set<Role>? = toRoles(rs.getArray(columnIndex))

    override fun getNullableResult(cs: CallableStatement, columnIndex: Int): Set<Role>? = toRoles(cs.getArray(columnIndex))

    private fun toRoles(array: java.sql.Array?): Set<Role>? {
        if (array == null) return null
        return try {
            @Suppress("UNCHECKED_CAST")
            (array.array as Array<String>).map(Role::valueOf).toSet()
        } finally {
            array.free()
        }
    }
}
