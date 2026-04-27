package cn.gupao.ai.service;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class ProgressService {

    public enum TaskStatus {
        PENDING,
        PROCESSING,
        COMPLETED,
        FAILED
    }

    public static class TaskProgress {
        private final String taskId;
        private final String fileName;
        private TaskStatus status;
        private int totalPages;
        private int processedPages;
        private int totalChunks;
        private int processedChunks;
        private String message;
        private final long startTime;
        private Long endTime;

        public TaskProgress(String taskId, String fileName) {
            this.taskId = taskId;
            this.fileName = fileName;
            this.status = TaskStatus.PENDING;
            this.totalPages = 0;
            this.processedPages = 0;
            this.totalChunks = 0;
            this.processedChunks = 0;
            this.message = "任务已创建";
            this.startTime = System.currentTimeMillis();
            this.endTime = null;
        }

        public String getTaskId() {
            return taskId;
        }

        public String getFileName() {
            return fileName;
        }

        public TaskStatus getStatus() {
            return status;
        }

        public void setStatus(TaskStatus status) {
            this.status = status;
            if (status == TaskStatus.COMPLETED || status == TaskStatus.FAILED) {
                this.endTime = System.currentTimeMillis();
            }
        }

        public int getTotalPages() {
            return totalPages;
        }

        public void setTotalPages(int totalPages) {
            this.totalPages = totalPages;
        }

        public int getProcessedPages() {
            return processedPages;
        }

        public void setProcessedPages(int processedPages) {
            this.processedPages = processedPages;
        }

        public int getTotalChunks() {
            return totalChunks;
        }

        public void setTotalChunks(int totalChunks) {
            this.totalChunks = totalChunks;
        }

        public int getProcessedChunks() {
            return processedChunks;
        }

        public void setProcessedChunks(int processedChunks) {
            this.processedChunks = processedChunks;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }

        public long getStartTime() {
            return startTime;
        }

        public Long getEndTime() {
            return endTime;
        }

        public long getDuration() {
            if (endTime != null) {
                return endTime - startTime;
            }
            return System.currentTimeMillis() - startTime;
        }

        public double getOverallProgress() {
            if (status == TaskStatus.COMPLETED) {
                return 1.0;
            }
            if (status == TaskStatus.FAILED) {
                return 0.0;
            }
            
            double pageProgress = totalPages > 0 ? (double) processedPages / totalPages * 0.4 : 0;
            double chunkProgress = totalChunks > 0 ? (double) processedChunks / totalChunks * 0.6 : 0;
            return pageProgress + chunkProgress;
        }

        public int getProgressPercentage() {
            return (int) (getOverallProgress() * 100);
        }
    }

    private final Map<String, TaskProgress> taskProgressMap = new ConcurrentHashMap<>();
    private final AtomicInteger taskCounter = new AtomicInteger(0);

    /**
     * 创建新任务
     */
    public String createTask(String fileName) {
        String taskId = "task-" + System.currentTimeMillis() + "-" + taskCounter.incrementAndGet();
        TaskProgress progress = new TaskProgress(taskId, fileName);
        taskProgressMap.put(taskId, progress);
        return taskId;
    }

    /**
     * 获取任务进度
     */
    public TaskProgress getTaskProgress(String taskId) {
        return taskProgressMap.get(taskId);
    }

    /**
     * 更新任务状态
     */
    public void updateTaskStatus(String taskId, TaskStatus status, String message) {
        TaskProgress progress = taskProgressMap.get(taskId);
        if (progress != null) {
            progress.setStatus(status);
            progress.setMessage(message);
        }
    }

    /**
     * 更新页面处理进度
     */
    public void updatePageProgress(String taskId, int totalPages, int processedPages) {
        TaskProgress progress = taskProgressMap.get(taskId);
        if (progress != null) {
            progress.setTotalPages(totalPages);
            progress.setProcessedPages(processedPages);
        }
    }

    /**
     * 更新分块处理进度
     */
    public void updateChunkProgress(String taskId, int totalChunks, int processedChunks) {
        TaskProgress progress = taskProgressMap.get(taskId);
        if (progress != null) {
            progress.setTotalChunks(totalChunks);
            progress.setProcessedChunks(processedChunks);
        }
    }

    /**
     * 清理旧任务（保留最近100个）
     */
    public void cleanupOldTasks() {
        if (taskProgressMap.size() > 100) {
            taskProgressMap.entrySet().stream()
                    .sorted((e1, e2) -> Long.compare(e2.getValue().getStartTime(), e1.getValue().getStartTime()))
                    .skip(100)
                    .map(Map.Entry::getKey)
                    .forEach(taskProgressMap::remove);
        }
    }

    /**
     * 删除任务
     */
    public void removeTask(String taskId) {
        taskProgressMap.remove(taskId);
    }
}