package de.interaapps.pastefy.model.queryparams;

import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.helper.AbstractDataHelper;
import org.javawebstack.abstractdata.AbstractElement;
import org.javawebstack.abstractdata.AbstractObject;
import org.javawebstack.http.router.Exchange;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.function.Consumer;

public class ListQueryParameters {
    public Integer page = 1;
    public Integer pageLimit;
    public String search;
    public AbstractObject filters = new AbstractObject();
    public String sort = null;

    public ListQueryParameters(Exchange exchange, Consumer<ListQueryParameters> function) {
        function.accept(this);
        AbstractObject params = exchange.getQueryParameters();
        int configLimit = Pastefy.getInstance().getConfig().getInt("pastefy.paginaton.pagelimit", 50);

        if (exchange.query("page") != null)
            page = de.interaapps.pastefy.helper.RequestHelper.positiveInt(exchange, "page", 1);

        pageLimit = configLimit;
        if (exchange.query("page_limit") != null)
            pageLimit = de.interaapps.pastefy.helper.RequestHelper.positiveInt(exchange, "page_limit", configLimit);

        if (exchange.query("search") != null)
            search = exchange.query("search");

        if (Pastefy.getInstance().getConfig().has("pastefy.paginaton.pagelimit")) {
            if (pageLimit > configLimit)
                pageLimit = configLimit;
        }

        if (exchange.query("sort") != null) {
            sort = exchange.query("sort");
            checkSort(sort);
        }

        if (params.has("filters")) {
            filters = AbstractElement.fromJson(params.get("filters").string()).object();
        } else if (params.has("filter")) {
            filters = params.get("filter").object();
            filters.forEach((key, value) -> filters.set(key, AbstractDataHelper.ifArrayConvertToArray(value)));
            filters = new AbstractObject().set("$and", filters);
        }
        // Only the server's own filters (added after this) may use other fields
        checkFilters(filters);
    }

    /**
     * Fields a caller may filter or sort by. Anything else is refused: with Elasticsearch, a filter on any indexed
     * field (an owner's email address, for one) could be used to work that field out one character at a time.
     */
    public static final java.util.Set<String> FILTER_FIELDS = java.util.Set.of(
            "key", "title", "userId", "forkedFrom", "encrypted", "type", "visibility", "storageType", "folder",
            "createdAt", "updatedAt", "expireAt");
    public static final java.util.Set<String> SORT_FIELDS = java.util.Set.of(
            "createdAt", "updatedAt", "expireAt", "title", "engagementScore", "starCount");
    private static final java.util.Set<String> OPERATORS = java.util.Set.of(
            "$eq", "$ne", "$null", "$notNull", "$gt", "$gte", "$lt", "$lte");

    private static void checkSort(String sort) {
        for (String field : sort.split(",")) {
            String name = field.replace("+", "").trim();
            if (!SORT_FIELDS.contains(name))
                throw new de.interaapps.pastefy.exceptions.HTTPException(400, "Can't sort by \"" + name + "\"");
        }
    }

    private static void checkFilters(AbstractElement filters) {
        if (filters == null || filters.isNull()) return;
        if (filters.isArray()) {
            filters.array().forEach(ListQueryParameters::checkFilters);
            return;
        }
        if (!filters.isObject())
            throw new de.interaapps.pastefy.exceptions.HTTPException(400, "Invalid filters");
        filters.object().forEach((key, value) -> {
            if (key.equals("$and") || key.equals("$or")) {
                checkFilters(AbstractDataHelper.ifArrayConvertToArray(value));
                return;
            }
            if (!FILTER_FIELDS.contains(key))
                throw new de.interaapps.pastefy.exceptions.HTTPException(400, "Can't filter by \"" + key + "\"");
            if (value.isObject())
                value.object().keys().forEach(op -> {
                    if (!OPERATORS.contains(op))
                        throw new de.interaapps.pastefy.exceptions.HTTPException(400, "Unknown filter operator \"" + op + "\"");
                });
            else if (value.isArray())
                throw new de.interaapps.pastefy.exceptions.HTTPException(400, "Invalid filter for \"" + key + "\"");
        });
    }

    public ListQueryParameters setFilter(String key, AbstractElement value) {
        filters.set(key, value);
        return this;
    }
    public ListQueryParameters setFilter(String key, String value) {
        filters.set(key, value);
        return this;
    }
    public <T extends Enum> ListQueryParameters setFilter(String key, T value) {
        return setFilter(key, value.name());
    }

    public ListQueryParameters setSearch(String search) {
        this.search = search;
        return this;
    }

    public ListQueryParameters setPage(int page) {
        this.page = page;
        return this;
    }

    public ListQueryParameters setPageLimit(int pageLimit) {
        this.pageLimit = pageLimit;
        return this;
    }

    public ListQueryParameters setSort(String sort) {
        this.sort = sort;
        return this;
    }

    public ListQueryParameters guarded(Exchange exchange) {
        return this;
    }

    public static String fromDate(long time) {
        if (Pastefy.getInstance().isElasticsearchEnabled()) {
            return String.valueOf(time);
        }
        Date date = new Date();
        date.setTime(time);
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }
}
