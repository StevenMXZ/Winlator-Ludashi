package com.winlator.cmod.xserver.extensions;

import android.util.SparseArray;

import com.winlator.cmod.xconnector.XInputStream;
import com.winlator.cmod.xconnector.XOutputStream;
import com.winlator.cmod.xconnector.XStreamLock;

import static com.winlator.cmod.xserver.XClientRequestHandler.RESPONSE_CODE_SUCCESS;
import com.winlator.cmod.xserver.Pixmap;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.XClient;
import com.winlator.cmod.xserver.XResource;
import com.winlator.cmod.xserver.XResourceManager;
import com.winlator.cmod.xserver.XServer;
import com.winlator.cmod.xserver.errors.BadFence;
import com.winlator.cmod.xserver.errors.BadIdChoice;
import com.winlator.cmod.xserver.errors.BadImplementation;
import com.winlator.cmod.xserver.errors.BadMatch;
import com.winlator.cmod.xserver.errors.XRequestError;

import java.io.IOException;
import java.util.ArrayList;

public class SyncExtension implements Extension, XResourceManager.OnResourceLifecycleListener {
    public static final byte MAJOR_OPCODE = -104;
    private final SparseArray<SyncFence> fences = new SparseArray<SyncFence>();
    private XServer xserver;

    private static abstract class ClientOpcodes {
        private static final byte INITIALIZE = 0;
        private static final byte CREATE_FENCE = 14;
        private static final byte TRIGGER_FENCE = 15;
        private static final byte RESET_FENCE = 16;
        private static final byte DESTROY_FENCE = 17;
        private static final byte AWAIT_FENCE = 19;
    }
    
    private class SyncFence {
        int fenceId;
        int drawableId;
        boolean triggered;
        ArrayList<Runnable> pendingPresents;
    }
    
    public SyncExtension(XServer xserver) {
        this.xserver = xserver;
        this.xserver.pixmapManager.addOnResourceLifecycleListener(this);
        this.xserver.windowManager.addOnResourceLifecycleListener(this);
    }

    @Override
    public String getName() {
        return "SYNC";
    }

    @Override
    public byte getMajorOpcode() {
        return MAJOR_OPCODE;
    }

    @Override
    public byte getFirstErrorId() {
        return Byte.MIN_VALUE;
    }

    @Override
    public byte getFirstEventId() {
        return 0;
    }

    private void initialize(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException {
        inputStream.skip(4);
        try (XStreamLock lock = outputStream.lock()) {
            outputStream.writeByte(RESPONSE_CODE_SUCCESS);
            outputStream.writeByte((byte)0);
            outputStream.writeShort(client.getSequenceNumber());
            outputStream.writeInt(0);
            outputStream.writeByte((byte)3);
            outputStream.writeByte((byte)1);
            outputStream.writePad(22);
        }
    }

    public boolean deferPresent(int id, Runnable present) throws BadFence {
        synchronized (fences) {
            SyncFence fence = fences.get(id);
            if (fence == null) throw new BadFence(id);
            if (fence.triggered) return false;
            if (fence.pendingPresents == null) fence.pendingPresents = new ArrayList<>();
            fence.pendingPresents.add(present);
            return true;
        }
    }

    public void setTriggered(int id) {
        ArrayList<Runnable> pending;
        synchronized (fences) {
            SyncFence fence = fences.get(id);
            if (fence == null) return;
            fence.triggered = true;
            pending = fence.pendingPresents;
            fence.pendingPresents = null;
            fences.notifyAll();
        }
        // A producer can signal on the same X connection. Never wait inside Present
        // or invoke callbacks while holding the fence lock.
        if (pending != null) {
            for (Runnable present : pending) present.run();
        }
    }

    private void createFence(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        synchronized (fences) {
            int drawableId = inputStream.readInt();
            int id = inputStream.readInt();

            if (fences.indexOfKey(id) >= 0) throw new BadIdChoice(id);

            boolean initiallyTriggered = inputStream.readByte() == 1;
            inputStream.skip(3);
            
            SyncFence fence = new SyncFence();
            fence.drawableId = drawableId;
            fence.fenceId = id;
            fence.triggered = initiallyTriggered;
            fences.put(id, fence);
        }
    }

    private void triggerFence(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        int id = inputStream.readInt();
        synchronized (fences) {
            if (fences.indexOfKey(id) < 0) throw new BadFence(id);
        }
        setTriggered(id);
    }

    private void resetFence(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        synchronized (fences) {
            int id = inputStream.readInt();
            if (fences.indexOfKey(id) < 0) throw new BadFence(id);

            SyncFence fence = fences.get(id);
            if (!fence.triggered) throw new BadMatch();
            
            fence.triggered = false;
        }
    }

    private void destroyFence(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        synchronized (fences) {
            int id = inputStream.readInt();
            if (fences.indexOfKey(id) < 0) throw new BadFence(id);
            fences.delete(id);
            fences.notifyAll();
        }
    }

    private void awaitFence(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        int length = client.getRemainingRequestLength();
        int[] ids = new int[length / 4];
        int i = 0;

        while (length >= 4) {
            ids[i++] = inputStream.readInt();
            length -= 4;
        }
        if (ids.length == 0) return;

        synchronized (fences) {
            while (true) {
                for (int id : ids) {
                    if (fences.indexOfKey(id) < 0) throw new BadFence(id);
                    SyncFence fence = fences.get(id);
                    if (fence.triggered) return;
                }
                try {
                    fences.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }
    
    @Override
    public void onFreeResource(XResource resource) {
        if (!(resource instanceof Pixmap) && !(resource instanceof Window)) return;
        synchronized (fences) {
            boolean removed = false;
            for (int i = fences.size() - 1; i >= 0; i--) {
                if (fences.valueAt(i).drawableId == resource.id) {
                    fences.removeAt(i);
                    removed = true;
                }
            }
            if (removed) fences.notifyAll();
        }
    }

    @Override
    public void handleRequest(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        int opcode = client.getRequestData();
        switch (opcode) {
            case ClientOpcodes.INITIALIZE:
                initialize(client, inputStream, outputStream);
                break;
            case ClientOpcodes.CREATE_FENCE :
                createFence(client, inputStream, outputStream);
                break;
            case ClientOpcodes.TRIGGER_FENCE:
                triggerFence(client, inputStream, outputStream);
                break;
            case ClientOpcodes.RESET_FENCE:
                resetFence(client, inputStream, outputStream);
                break;
            case ClientOpcodes.DESTROY_FENCE:
                destroyFence(client, inputStream, outputStream);
                break;
            case ClientOpcodes.AWAIT_FENCE:
                awaitFence(client, inputStream, outputStream);
                break;
            default:
                throw new BadImplementation();
        }
    }
}
