package com.ltyksa.gltuschedule.notification;

// A single notification slot owned by the app. No package, channel or intent supplied by the service.
interface IIslandPublisher {
    boolean publish(String focusParameters);
}
