package io.github.ns2pro.android;
interface IPad {
    int openPad(IBinder owner) = 1;
    long submit(in int[] state, boolean clearEffects) = 2;
    void closePad() = 3;
    void destroy() = 16777114;
}
