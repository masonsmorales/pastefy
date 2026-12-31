package de.interaapps.pastefy.model.database;

import org.javawebstack.orm.Model;
import org.javawebstack.orm.annotation.Column;
import org.javawebstack.orm.annotation.Dates;
import org.javawebstack.orm.annotation.Table;

import java.sql.Timestamp;

/** One-time password reset code for a local account. Only a SHA-256 hash of the code is stored. */
@Dates
@Table("password_reset_codes")
public class PasswordResetCode extends Model {
    @Column
    public int id;

    @Column(size = 8)
    public String userId;

    @Column(size = 64)
    public String codeHash;

    @Column
    public Timestamp expiresAt;

    @Column
    public Integer attempts = 0;

    @Column
    public Timestamp createdAt;

    @Column
    public Timestamp updatedAt;
}
