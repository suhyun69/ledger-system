package com.example.member.command.domain

import com.example.member.common.BaseTimeEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes

@Entity
@Table(name = "member")
class Member(
    @Column(nullable = false, unique = true)
    val email: String,

    @Column(nullable = false)
    var password: String,          // BCrypt 해시

    roles: Set<Role> = setOf(Role.USER),
) : BaseTimeEntity() {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    val id: Long? = null

    // PostgreSQL varchar[] 매핑. enum 배열 직접 매핑 대신 문자열 배열로 저장하고 도메인에서 변환한다.
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "roles", columnDefinition = "varchar(20)[]", nullable = false)
    private var roleNames: Array<String> = roles.map { it.name }.sorted().toTypedArray()

    val roles: Set<Role> get() = roleNames.map(Role::valueOf).toSet()
}
