package dev.ioncher.bridge;

// HOME has submitted a frame without the leased icons. Not a display-present fence.
oneway interface IHomeIconsReady {
    void ready(long id);
}
