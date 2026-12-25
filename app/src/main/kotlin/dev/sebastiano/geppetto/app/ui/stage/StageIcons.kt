// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.stage

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Geppetto's own icons: 24 dp, drawn with one round 2 dp line, to sit well next to the heavy titles. */
object StageIcons {
    val Keyboard = line("Keyboard", "M4,6h16a2,2 0,0 1,2 2v8a2,2 0,0 1,-2 2h-16a2,2 0,0 1,-2 -2v-8a2,2 0,0 1,2 -2zM6.5,10h0.01M10.2,10h0.01M13.8,10h0.01M17.5,10h0.01M8,14h8")
    val Command = line("Command", "M9,9V6a3,3 0,1 0,-3 3zM9,9h6M15,9h3a3,3 0,1 0,-3 -3zM15,9v6M15,15v3a3,3 0,1 0,3 -3zM15,15h-6M9,15h-3a3,3 0,1 0,3 3zM9,15v-6")
    val Files = line("Files", "M3,7a2,2 0,0 1,2 -2h4l2.5,3h7.5a2,2 0,0 1,2 2v7a2,2 0,0 1,-2 2h-14a2,2 0,0 1,-2 -2z")
    val Trackpad = line("Trackpad", "M5,4h14a2,2 0,0 1,2 2v12a2,2 0,0 1,-2 2h-14a2,2 0,0 1,-2 -2v-12a2,2 0,0 1,2 -2zM3,15h18M12,15v5")
    val Direct = line("Direct", "M5,3.5l5,15.5l2.8,-6.2l6.2,-2.8zM13.5,13.5l6,6")
    val Fit = line("Fit", "M4,9v-3a2,2 0,0 1,2 -2h3M15,4h3a2,2 0,0 1,2 2v3M20,15v3a2,2 0,0 1,-2 2h-3M9,20h-3a2,2 0,0 1,-2 -2v-3")
    val Camera = line("Camera", "M4,8h3.5l1.5,-3h6l1.5,3h3.5a1.5,1.5 0,0 1,1.5 1.5v8.5a1.5,1.5 0,0 1,-1.5 1.5h-16a1.5,1.5 0,0 1,-1.5 -1.5v-8.5a1.5,1.5 0,0 1,1.5 -1.5zM12,10.2a3.2,3.2 0,1 0,0.01 0z")
    val Record = line("Record", "M12,3a9,9 0,1 0,0.01 0zM12,9a3,3 0,1 0,0.01 0z")
    val Stop = line("Stop", "M12,3a9,9 0,1 0,0.01 0zM9.5,9.5h5v5h-5z")
    val Screen = line("Screen", "M4,4h16a1.5,1.5 0,0 1,1.5 1.5v9.5a1.5,1.5 0,0 1,-1.5 1.5h-16a1.5,1.5 0,0 1,-1.5 -1.5v-9.5a1.5,1.5 0,0 1,1.5 -1.5zM12,16.5v3.5M8,20h8")

    // The kinds of Mac, after Apple's own pictures of them.
    val Laptop = line("Laptop", "M5.5,4.5h13a1.5,1.5 0,0 1,1.5 1.5v9.5h-16v-9.5a1.5,1.5 0,0 1,1.5 -1.5zM11,6h2M2,19.5h20")
    val IMac = line("IMac", "M4,3.5h16a1.5,1.5 0,0 1,1.5 1.5v10a1.5,1.5 0,0 1,-1.5 1.5h-16a1.5,1.5 0,0 1,-1.5 -1.5v-10a1.5,1.5 0,0 1,1.5 -1.5zM2.5,12.5h19M12,16.5v4M8,20.5h8")
    val Mini = line("Mini", "M5,8h14a2.5,2.5 0,0 1,2.5 2.5v3a2.5,2.5 0,0 1,-2.5 2.5h-14a2.5,2.5 0,0 1,-2.5 -2.5v-3a2.5,2.5 0,0 1,2.5 -2.5zM7,12h0.01M10.5,12h0.01M17.5,12h0.01")
    val Studio = line("Studio", "M4,6h16a1.5,1.5 0,0 1,1.5 1.5v7a1.5,1.5 0,0 1,-1.5 1.5h-16a1.5,1.5 0,0 1,-1.5 -1.5v-7a1.5,1.5 0,0 1,1.5 -1.5zM6.5,11.5v1M10,11.5v1M14.5,12h3M6,19.5h12")
    val Pro = line("Pro", "M6.5,6.5h11a1.5,1.5 0,0 1,1.5 1.5v9a1.5,1.5 0,0 1,-1.5 1.5h-11a1.5,1.5 0,0 1,-1.5 -1.5v-9a1.5,1.5 0,0 1,1.5 -1.5zM8,6.5v-2.5a1.5,1.5 0,0 1,1.5 -1.5h5a1.5,1.5 0,0 1,1.5 1.5v2.5M6,21.8h2.5M15.5,21.8h2.5M9.7,10.7h0.01M14.3,10.7h0.01M9.7,14.6h0.01M14.3,14.6h0.01")

    val Scan = line("Scan", "M3,8v-3.5a1.5,1.5 0,0 1,1.5 -1.5h3.5M16,3h3.5a1.5,1.5 0,0 1,1.5 1.5v3.5M21,16v3.5a1.5,1.5 0,0 1,-1.5 1.5h-3.5M8,21h-3.5a1.5,1.5 0,0 1,-1.5 -1.5v-3.5M8,8h2.5v2.5h-2.5zM13.5,8h2.5v2.5h-2.5zM8,13.5h2.5v2.5h-2.5zM13.5,13.5h0.01M16,16h0.01")

    // How the phone reaches a Mac.
    val LocalNetwork = line("LocalNetwork", "M3,9.5a13,13 0,0 1,18 0M6.8,13.8a7.5,7.5 0,0 1,10.4 0M12,18.5h0.01")
    val Mesh = line("Mesh", "M12,3a2.5,2.5 0,1 0,0.01 0zM5.5,16a2.5,2.5 0,1 0,0.01 0zM18.5,16a2.5,2.5 0,1 0,0.01 0zM10.7,7.7l-4,8.3M13.3,7.7l4,8.3M8,18.5h8")
    val Shield = line("Shield", "M12,3l7.5,3v5.5c0,4.5 -3,7.8 -7.5,9.5c-4.5,-1.7 -7.5,-5 -7.5,-9.5v-5.5z")
    val Phone = line("Phone", "M8,2.5h8a2,2 0,0 1,2 2v15a2,2 0,0 1,-2 2h-8a2,2 0,0 1,-2 -2v-15a2,2 0,0 1,2 -2zM11,18.5h2")
    val Close = line("Close", "M6,6l12,12M18,6l-12,12")

    val Mail = line("Mail", "M4,5h16a1.5,1.5 0,0 1,1.5 1.5v11a1.5,1.5 0,0 1,-1.5 1.5h-16a1.5,1.5 0,0 1,-1.5 -1.5v-11a1.5,1.5 0,0 1,1.5 -1.5zM3,7l9,6.5l9,-6.5")
    val Share = line("Share", "M12,15v-12M7.5,7l4.5,-4.5l4.5,4.5M5,12v7a1.5,1.5 0,0 0,1.5 1.5h11a1.5,1.5 0,0 0,1.5 -1.5v-7")
    val Unfold = line("Unfold", "M6,9.5l6,6l6,-6")

    // Keys of a Mac keyboard.
    val Control = line("Control", "M6,14l6,-6l6,6")
    val Option = line("Option", "M3,6h5.5l7,12h5.5M14,6h7")
    val Shift = line("Shift", "M12,4l8.5,8.5h-4.5v7h-8v-7h-4.5z")
    val DeleteForward = line("DeleteForward", "M4,6h10.5l6,6l-6,6h-10.5a1,1 0,0 1,-1 -1v-10a1,1 0,0 1,1 -1zM8,9.8l4.4,4.4M12.4,9.8l-4.4,4.4")
    val Left = line("Left", "M20,12h-16M10,6l-6,6l6,6")
    val Right = line("Right", "M4,12h16M14,6l6,6l-6,6")
    val Up = line("Up", "M12,20v-16M6,10l6,-6l6,6")
    val Down = line("Down", "M12,4v16M6,14l6,6l6,-6")
    val PageUp = line("PageUp", "M12,21v-18M6.5,8.5l5.5,-5.5l5.5,5.5M8,13h8M8,17h8")
    val PageDown = line("PageDown", "M12,3v18M6.5,15.5l5.5,5.5l5.5,-5.5M8,7h8M8,11h8")

    private fun line(name: String, path: String): ImageVector =
        ImageVector.Builder(name = "Stage.$name", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}
