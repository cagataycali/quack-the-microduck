package technology.tiny.quack.system.widget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import technology.tiny.quack.system.NewsWork

/** A tap on the time asks the dashboard again, a tap on the camera also for a new picture. */
class Refresh : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = NewsWork.look(context, fresh = 3.0, camera = parameters[camera] == true)
    companion object { val camera = ActionParameters.Key<Boolean>("camera") }
}
