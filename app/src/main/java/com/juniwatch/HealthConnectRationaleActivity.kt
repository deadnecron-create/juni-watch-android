package com.juniwatch

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class HealthConnectRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val message = TextView(this).apply {
            text = """
                Juni Watch запрашивает доступ только для чтения следующих данных из Health Connect:
                
                • шаги;
                • пульс;
                • сон;
                • активные калории;
                • пройденное расстояние.
                
                Данные используются для формирования сводки здоровья и активности внутри приложения.
                Juni Watch не изменяет записи Health Connect и не отправляет эти данные на сервер.
                Доступ можно в любой момент отозвать в настройках Health Connect.
            """.trimIndent()
            textSize = 16f
            setPadding(48, 48, 48, 48)
            gravity = Gravity.START
        }
        setContentView(message)
    }
}
