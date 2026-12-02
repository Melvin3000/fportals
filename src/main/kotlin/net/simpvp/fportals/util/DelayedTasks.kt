package net.simpvp.fportals.util

/**
 * Tiny replacement for Bukkit's runTaskLater: schedules tasks that run
 * N server ticks from now. Processed once per server tick.
 */
object DelayedTasks {

	private val queue = ArrayDeque<Pair<Int, () -> Unit>>()

	fun schedule(ticks: Int, task: () -> Unit) {
		queue.addLast(ticks to task)
	}

	fun tick() {
		val remaining = ArrayDeque<Pair<Int, () -> Unit>>()
		for ((ticks, task) in queue) {
			if (ticks <= 1) {
				task()
			} else {
				remaining.addLast((ticks - 1) to task)
			}
		}
		queue.clear()
		queue.addAll(remaining)
	}
}
