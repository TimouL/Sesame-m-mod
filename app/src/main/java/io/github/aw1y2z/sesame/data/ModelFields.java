package io.github.aw1y2z.sesame.data;

import java.util.LinkedHashMap;

//@Data
public final class ModelFields extends LinkedHashMap<String, ModelField<?>> {

    public void addField(ModelField<?> modelField) {
        put(modelField.getCode(), modelField);
    }

    public void bindParent(String parentCode, String... childCodes) {
        for (String child : childCodes) {
            ModelField<?> f = get(child);
            if (f != null) {
                f.setDependsOn(parentCode);
            }
        }
    }

}