package de.interaapps.pastefy.model.requests.paste;

import org.javawebstack.validator.rule.RequiredRule;

import java.util.List;

public class SetTagsRequest {
    /** The complete new tag list (replaces the current tags). */
    @RequiredRule
    public List<String> tags;
}
