package com.liskovsoft.mediaserviceinterfaces.data;

import java.util.List;

/** DALAN: a page, or a part of one, of a feed made of titled rows. */
public interface SectionList {
    List<MediaGroup> getGroups();
    /** True if ContentService.continueSectionsObserve() can load the page after this one. Only a page's last part says so. */
    boolean hasNextPage();
}
