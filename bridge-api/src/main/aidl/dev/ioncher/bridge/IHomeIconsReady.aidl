package dev.ioncher.bridge;

// HOME has submitted the requested hidden/revealed icon frame. Not a display-present fence.
oneway interface IHomeIconsReady {
    void ready(long id);
}
