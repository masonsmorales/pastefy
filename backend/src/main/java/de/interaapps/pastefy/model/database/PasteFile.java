package de.interaapps.pastefy.model.database;

import org.javawebstack.orm.Model;
import org.javawebstack.orm.Repo;
import org.javawebstack.orm.annotation.Column;
import org.javawebstack.orm.annotation.Dates;
import org.javawebstack.orm.annotation.Filterable;
import org.javawebstack.orm.annotation.Table;

import java.sql.Timestamp;

/**
 * The uploaded file behind a paste of type {@link Paste.Type#FILE}. The bytes live in the upload directory under a
 * path built from the paste key only; the uploader's file name is kept here for display and downloads.
 */
@Dates
@Table("paste_files")
public class PasteFile extends Model {
    @Column
    public int id;

    @Column(size = 8)
    @Filterable
    public String paste;

    @Column(size = 255)
    public String fileName;

    /** Media type the uploader's browser declared. Shown to users only, never used to serve the file. */
    @Column(size = 127)
    public String contentType;

    /** Media type found from the file's first bytes. Only these raster image types are ever shown inline. */
    @Column(size = 32)
    public String detectedType;

    @Column
    public Long size;

    @Column(size = 64)
    public String sha256;

    /** Path relative to the upload directory. */
    @Column(size = 255)
    public String storagePath;

    @Column
    public Timestamp createdAt;

    @Column
    public Timestamp updatedAt;

    public static PasteFile forPaste(String pasteKey) {
        return Repo.get(PasteFile.class).where("paste", pasteKey).first();
    }
}
