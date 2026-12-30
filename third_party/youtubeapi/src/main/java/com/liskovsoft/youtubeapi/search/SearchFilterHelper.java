package com.liskovsoft.youtubeapi.search;

import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions;
import com.liskovsoft.sharedutils.helpers.Helpers;

import java.io.ByteArrayOutputStream;

import okio.ByteString;

final class SearchFilterHelper {
    private SearchFilterHelper() {
    }

    private static final int UPLOAD_DATE_ALL = 0;
    private static final int UPLOAD_DATE_LAST_HOUR = 1;
    private static final int UPLOAD_DATE_TODAY = 2;
    private static final int UPLOAD_DATE_THIS_WEEK = 3;
    private static final int UPLOAD_DATE_THIS_MONTH = 4;
    private static final int UPLOAD_DATE_THIS_YEAR = 5;

    private static final int DURATION_ANY = 0;
    private static final int DURATION_UNDER_4 = 1;
    private static final int DURATION_BETWEEN_4_20 = 2;
    private static final int DURATION_OVER_20 = 3;

    private static final int TYPE_ANY = 0;
    private static final int TYPE_VIDEO = 1;
    private static final int TYPE_CHANNEL = 2;
    private static final int TYPE_PLAYLIST = 3;
    private static final int TYPE_MOVIE = 4;

    private static final int SORT_BY_RELEVANCE = 0;
    private static final int SORT_BY_UPLOAD_DATE = 1;
    private static final int SORT_BY_VIEW_COUNT = 2;
    private static final int SORT_BY_RATING = 3;

    /**
     * DALAN: builds the value (base64 of a protobuf message) for every combination. Upstream has a table of 34: any other
     * combination was silently ignored, and the last three in it asked for something else.
     */
    public static String toParams(int options) {
        if (options == -1 || options == 0) {
            return null;
        }

        int date = getUploadDateIndex(options);
        int duration = getDurationIndex(options);
        int type = getTypeIndex(options);
        int sort = getSortByIndex(options);

        if (type == TYPE_ANY && (date != UPLOAD_DATE_ALL || duration != DURATION_ANY || sort == SORT_BY_VIEW_COUNT || sort == SORT_BY_RATING)) {
            type = TYPE_VIDEO; // the only ones that have it
        }

        ByteArrayOutputStream filters = new ByteArrayOutputStream();
        writeField(filters, 1, date);
        writeField(filters, 2, type);
        writeField(filters, 3, duration == DURATION_BETWEEN_4_20 ? 3 : duration == DURATION_OVER_20 ? 2 : duration);
        writeField(filters, 8, Helpers.check(options, SearchOptions.FEATURE_LIVE) ? 1 : 0);
        writeField(filters, 14, Helpers.check(options, SearchOptions.FEATURE_4K) ? 1 : 0);
        writeField(filters, 25, Helpers.check(options, SearchOptions.FEATURE_HDR) ? 1 : 0);

        ByteArrayOutputStream result = new ByteArrayOutputStream();
        writeField(result, 1, sort == SORT_BY_UPLOAD_DATE ? 2 : sort == SORT_BY_VIEW_COUNT ? 3 : sort == SORT_BY_RATING ? 1 : 0);

        if (filters.size() > 0) {
            result.write(2 << 3 | 2); // a message
            result.write(filters.size());
            result.write(filters.toByteArray(), 0, filters.size());
        }

        return ByteString.of(result.toByteArray()).base64Url().replace("=", "%3D");
    }

    /** Small numbers only. */
    private static void writeField(ByteArrayOutputStream out, int field, int value) {
        if (value == 0) {
            return;
        }

        int key = field << 3;

        if (key > 127) {
            out.write(key & 127 | 128);
            key >>= 7;
        }

        out.write(key);
        out.write(value);
    }

    private static int getUploadDateIndex(int options) {
        int index = UPLOAD_DATE_ALL;

        if (Helpers.check(options, SearchOptions.UPLOAD_DATE_LAST_HOUR)) {
            index = UPLOAD_DATE_LAST_HOUR;
        } else if (Helpers.check(options, SearchOptions.UPLOAD_DATE_TODAY)) {
            index = UPLOAD_DATE_TODAY;
        } else if (Helpers.check(options, SearchOptions.UPLOAD_DATE_THIS_WEEK)) {
            index = UPLOAD_DATE_THIS_WEEK;
        } else if (Helpers.check(options, SearchOptions.UPLOAD_DATE_THIS_MONTH)) {
            index = UPLOAD_DATE_THIS_MONTH;
        } else if (Helpers.check(options, SearchOptions.UPLOAD_DATE_THIS_YEAR)) {
            index = UPLOAD_DATE_THIS_YEAR;
        }

        return index;
    }

    private static int getDurationIndex(int options) {
        int index = DURATION_ANY;

        if (Helpers.check(options, SearchOptions.DURATION_UNDER_4)) {
            index = DURATION_UNDER_4;
        } else if (Helpers.check(options, SearchOptions.DURATION_BETWEEN_4_20)) {
            index = DURATION_BETWEEN_4_20;
        } else if (Helpers.check(options, SearchOptions.DURATION_OVER_20)) {
            index = DURATION_OVER_20;
        }

        return index;
    }

    private static int getTypeIndex(int options) {
        int index = TYPE_ANY;

        if (Helpers.check(options, SearchOptions.TYPE_VIDEO)) {
            index = TYPE_VIDEO;
        } else if (Helpers.check(options, SearchOptions.TYPE_CHANNEL)) {
            index = TYPE_CHANNEL;
        } else if (Helpers.check(options, SearchOptions.TYPE_PLAYLIST)) {
            index = TYPE_PLAYLIST;
        } else if (Helpers.check(options, SearchOptions.TYPE_MOVIE)) {
            index = TYPE_MOVIE;
        }

        return index;
    }

    private static int getSortByIndex(int options) {
        int index = SORT_BY_RELEVANCE;

        if (Helpers.check(options, SearchOptions.SORT_BY_UPLOAD_DATE)) {
            index = SORT_BY_UPLOAD_DATE;
        } else if (Helpers.check(options, SearchOptions.SORT_BY_VIEW_COUNT)) {
            index = SORT_BY_VIEW_COUNT;
        } else if (Helpers.check(options, SearchOptions.SORT_BY_RATING)) {
            index = SORT_BY_RATING;
        }

        return index;
    }
}
