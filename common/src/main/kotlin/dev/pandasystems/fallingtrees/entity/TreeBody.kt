package dev.pandasystems.fallingtrees.entity

import org.joml.Matrix3d

class TreeBody(centers: DoubleArray, masses: DoubleArray) {
	val mass: Double
	val centerOfMassX: Double
	val centerOfMassY: Double
	val centerOfMassZ: Double
	val inverseInertia: Matrix3d

	init {
		val blockCount = masses.size

		var totalMass = 0.0
		var weightedSumX = 0.0
		var weightedSumY = 0.0
		var weightedSumZ = 0.0
		for (block in 0 until blockCount) {
			val blockMass = masses[block]

			totalMass += blockMass
			weightedSumX += blockMass * centers[block * 3]
			weightedSumY += blockMass * centers[block * 3 + 1]
			weightedSumZ += blockMass * centers[block * 3 + 2]
		}

		mass = if (totalMass > 0.0) totalMass else 1.0
		centerOfMassX = weightedSumX / mass
		centerOfMassY = weightedSumY / mass
		centerOfMassZ = weightedSumZ / mass

		var spinAboutX = 0.0
		var spinAboutY = 0.0
		var spinAboutZ = 0.0
		var couplingXY = 0.0
		var couplingXZ = 0.0
		var couplingYZ = 0.0
		for (block in 0 until blockCount) {
			val blockMass = masses[block]
			val offsetX = centers[block * 3] - centerOfMassX
			val offsetY = centers[block * 3 + 1] - centerOfMassY
			val offsetZ = centers[block * 3 + 2] - centerOfMassZ
			val distanceSquared = offsetX * offsetX + offsetY * offsetY + offsetZ * offsetZ

			spinAboutX += blockMass * (distanceSquared - offsetX * offsetX) + blockMass / 6.0
			spinAboutY += blockMass * (distanceSquared - offsetY * offsetY) + blockMass / 6.0
			spinAboutZ += blockMass * (distanceSquared - offsetZ * offsetZ) + blockMass / 6.0

			couplingXY -= blockMass * offsetX * offsetY
			couplingXZ -= blockMass * offsetX * offsetZ
			couplingYZ -= blockMass * offsetY * offsetZ
		}

		inverseInertia = Matrix3d(
			spinAboutX, couplingXY, couplingXZ,
			couplingXY, spinAboutY, couplingYZ,
			couplingXZ, couplingYZ, spinAboutZ
		).invert()
	}
}
