package de.interaapps.pastefy.model.database;

import org.javawebstack.orm.Model;
import org.javawebstack.orm.annotation.Column;
import org.javawebstack.orm.annotation.Dates;
import org.javawebstack.orm.annotation.Table;

import java.sql.Timestamp;

/**
 * A deleted paste whose removal from Elasticsearch failed. The paste row is already gone, so this keeps the ID
 * until a retry removes the search copy.
 */
@Dates
@Table("elastic_pending_deletes")
public class ElasticPendingDelete extends Model {
    @Column
    public int id;

    @Column
    public int pasteId;

    @Column
    public Timestamp createdAt;

    @Column
    public Timestamp updatedAt;
}
