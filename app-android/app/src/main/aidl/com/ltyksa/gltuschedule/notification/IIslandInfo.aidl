package com.ltyksa.gltuschedule.notification;

import android.os.Bundle;
import com.ltyksa.gltuschedule.notification.IIslandPublisher;

interface IIslandInfo {
    int getServicePid() = 1;
    int getIslandSupport() = 2;
    String getHyperOsVersion() = 3;
    boolean dispatch(in Bundle request, IIslandPublisher publisher) = 4;
    void destroy() = 16777114;
}
