import { registerPlugin, Capacitor } from '@capacitor/core';
import type { PluginListenerHandle } from '@capacitor/core';

export interface StartDetectionOptions {
    cameraSource?: 'back' | 'front';
    sensitivity?: number;
    cooldownSeconds?: number;
    videoDurationSeconds?: number;
    photoIntervalSeconds?: number;
    maxPhotosPerEvent?: number;
    startDelaySeconds?: number;
    recordVideo?: boolean;
    recordPhoto?: boolean;
    enableAlerts?: boolean;
    enableSaveNotifs?: boolean;
}

export interface MotionEvent {
    id?: number;
    time: string;
    intensity: number;
    file?: string;
}

export interface MediaItem {
    id: number;
    name: string;
    mime?: string;
    size: number;
    date: number; // epoch sec
    duration?: number;
    width?: number;
    height?: number;
    type: 'photo' | 'video';
}

export interface MotionDetectorPluginInterface {
    startDetection(options: StartDetectionOptions): Promise<{ success: boolean }>;
    stopDetection(): Promise<{ success: boolean }>;
    isRunning(): Promise<{ running: boolean }>;
    getEvents(): Promise<{ events: MotionEvent[] }>;
    clearEvents(): Promise<{ success: boolean }>;
    listMedia(): Promise<{ items: MediaItem[]; error?: string }>;
    requestMediaPermission(): Promise<{ granted: boolean; requested?: boolean }>;
    deleteMedia(options: { id: number; type: 'photo' | 'video' }): Promise<{ success: boolean }>;
    deleteMediaMany(options: { items: { id: number; type: 'photo' | 'video' }[] }): Promise<{ deleted: number; failed: number }>;
    deleteAllMedia(): Promise<{ success: boolean; deleted: number }>;
    cropPhoto(options: { id: number; x: number; y: number; w: number; h: number }): Promise<{ success: boolean; uri?: string; error?: string }>;
    getThumbnail(options: { id: number; type: 'photo' | 'video' }): Promise<{ b64: string; error?: string }>;
    getFullImage(options: { id: number; type: 'photo' | 'video' }): Promise<{ b64: string; error?: string }>;
    openMedia(options: { id: number; type: 'photo' | 'video' }): Promise<{ success: boolean }>;
    testTelegram(options: { token: string; chatId: string }): Promise<{ ok: boolean; code: number; description: string }>;
    addListener(eventName: 'previewFrame', listenerFunc: (data: { data: string }) => void): Promise<PluginListenerHandle>;
    addListener(eventName: 'motionEvent', listenerFunc: (data: { data: string }) => void): Promise<PluginListenerHandle>;
    addListener(eventName: 'stateEvent', listenerFunc: (data: { running: boolean }) => void): Promise<PluginListenerHandle>;
    addListener(eventName: 'countdown', listenerFunc: (data: { data: string }) => void): Promise<PluginListenerHandle>;
    removeAllListeners(): Promise<void>;
}

/** Нативный плагин детекции. На Android — сервис CameraX, в браузере — заглушка. */
export const MotionDetector = registerPlugin<MotionDetectorPluginInterface>('MotionDetector', {
    web: () => ({
        async startDetection() { return { success: false }; },
        async stopDetection() { return { success: false }; },
        async isRunning() { return { running: false }; },
        async getEvents() { return { events: [] }; },
        async clearEvents() { return { success: false }; },
        async listMedia() { return { items: [] as MediaItem[] }; },
        async requestMediaPermission() { return { granted: true }; },
        async deleteMedia() { return { success: false }; },
        async deleteMediaMany() { return { deleted: 0, failed: 0 }; },
        async deleteAllMedia() { return { success: false, deleted: 0 }; },
        async cropPhoto() { return { success: false }; },
        async getThumbnail() { return { b64: '' }; },
        async getFullImage() { return { b64: '' }; },
        async openMedia() { return { success: false }; },
        async testTelegram() { return { ok: false, code: 0, description: '' }; },
    }),
});

/** На Android (нативная платформа)? */
export function isNative(): boolean {
    return Capacitor.getPlatform() === 'android';
}
