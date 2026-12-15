package com.sensorfree

/** Qué significa cada estadística. Se busca por el comienzo del nombre que se ve en pantalla. */
object Glossary {
    private class Entry(val names: String, val es: String, val en: String)

    private val entries = listOf(
        Entry("Resumen|Summary", "Las cifras principales del periodo elegido. Se calculan con un valor por cada 15 minutos.", "The main figures for the chosen period. They use one value for every 15 minutes."),
        Entry("Promedio|Average", "La media de tus lecturas en el periodo.", "The mean of your readings in the period."),
        Entry("GMI", "Indicador de manejo de la glucosa: calcula, a partir del promedio, una cifra parecida a la hemoglobina glicosilada (A1c). No sustituye el análisis de laboratorio y es más fiable con 14 días o más.", "Glucose Management Indicator: from your average it works out a figure similar to glycated haemoglobin (A1c). It does not replace a lab test and is more reliable with 14 days or more."),
        Entry("Variabilidad|Variability", "Coeficiente de variación: cuánto sube y baja tu glucosa respecto al promedio. Hasta 36 % se considera estable.", "Coefficient of variation: how much your glucose swings compared with its average. Up to 36 % counts as stable."),
        Entry("Desviación|Standard deviation|Std. deviation", "Cuánto se alejan normalmente las lecturas del promedio. Más baja significa más estable.", "How far readings usually are from the average. Lower means steadier."),
        Entry("Mediana|Median", "El valor del medio: la mitad de las lecturas están por encima y la otra mitad por debajo.", "The middle value: half of the readings are above it and half below."),
        Entry("Mínima / máxima|Lowest / highest", "La lectura más baja y la más alta del periodo.", "The lowest and highest reading in the period."),
        Entry("Mínima|Lowest", "La lectura más baja del periodo.", "The lowest reading in the period."),
        Entry("Máxima|Highest", "La lectura más alta del periodo.", "The highest reading in the period."),
        Entry("Noche|Night", "Promedio de la madrugada (0 a 6 h) comparado con el resto del día.", "Average overnight (0 to 6 h) compared with the rest of the day."),
        Entry("Datos disponibles|Data coverage", "Qué parte del periodo tiene lecturas guardadas. Con poco porcentaje, las demás cifras son solo orientativas.", "How much of the period has stored readings. When it is low, the other figures are only rough."),
        Entry("Sensor", "Días que lleva puesto el sensor actual.", "How many days the current sensor has been on."),
        Entry("Tiempo en rango|Time in range", "Qué parte del tiempo estuviste en cada franja. Las franjas son las del consenso internacional y no cambian con tus alertas. Referencia habitual para adultos: más de 70 % entre 70 y 180 mg/dL.", "The share of time spent in each band. The bands follow the international consensus and do not change with your alerts. Usual reference for adults: more than 70 % between 70 and 180 mg/dL."),
        Entry("Muy baja|Very low", "Tiempo por debajo de 54 mg/dL. Referencia habitual: menos de 1 %.", "Time below 54 mg/dL. Usual reference: under 1 %."),
        Entry("Baja|Low", "Tiempo entre 54 y 69 mg/dL. Referencia habitual: por debajo de 70 menos de 4 % en total.", "Time from 54 to 69 mg/dL. Usual reference: under 4 % below 70 in total."),
        Entry("En rango|In range", "Tiempo entre 70 y 180 mg/dL. Referencia habitual: más de 70 %.", "Time from 70 to 180 mg/dL. Usual reference: more than 70 %."),
        Entry("Muy alta|Very high", "Tiempo por encima de 250 mg/dL. Referencia habitual: menos de 5 %.", "Time above 250 mg/dL. Usual reference: under 5 %."),
        Entry("Alta|High", "Tiempo entre 181 y 250 mg/dL. Referencia habitual: por encima de 180 menos de 25 % en total.", "Time from 181 to 250 mg/dL. Usual reference: under 25 % above 180 in total."),
        Entry("Episodios bajos vs. anterior|Low episodes vs. previous", "Cuántos episodios bajos más (+) o menos (-) que en el periodo anterior de igual duración.", "How many more (+) or fewer (-) low episodes than in the previous period of the same length."),
        Entry("Episodios bajos|Low episodes|Bajas|Lows", "Veces que bajaste de 70 mg/dL. Lecturas bajas seguidas cuentan como un solo episodio.", "Times you dropped below 70 mg/dL. Consecutive low readings count as one episode."),
        Entry("Episodios altos|High episodes|Altas|Highs", "Veces que superaste 180 mg/dL. Lecturas altas seguidas cuentan como un solo episodio.", "Times you went above 180 mg/dL. Consecutive high readings count as one episode."),
        Entry("Patrón por hora|Pattern by hour", "Junta todos los días del periodo hora por hora. La línea es el valor típico (mediana); la banda oscura abarca la mitad de las lecturas y la clara, 8 de cada 10. Sirve para ver a qué horas sueles subir o bajar.", "Puts all the days of the period together hour by hour. The line is the typical value (median); the dark band holds half of the readings and the light one 8 in 10. It shows at what times you tend to rise or fall."),
        Entry("Observaciones|Observations", "Frases generadas automáticamente a partir de tus cifras. No son un diagnóstico.", "Sentences generated automatically from your figures. They are not a diagnosis."),
        Entry("Análisis avanzado|Advanced analysis", "Índices que usan los estudios sobre glucosa continua. Toca cada uno para ver qué significa.", "Indexes used in continuous glucose studies. Tap each one to see what it means."),
        Entry("Rango estrecho|Tight range", "Tiempo entre 70 y 140 mg/dL, una franja más exigente, cercana a la de personas sin diabetes.", "Time from 70 to 140 mg/dL, a stricter band close to that of people without diabetes."),
        Entry("Índice de riesgo GRI|Glycemia Risk Index", "Resume en una sola nota de 0 a 100 el tiempo en bajas y altas, dando más peso a las bajas. Cuanto más cerca de 0, mejor.", "Sums up time low and high in a single score from 0 to 100, weighing lows more. The closer to 0, the better."),
        Entry("Riesgo de hipoglucemia|Low glucose risk", "LBGI: mide la frecuencia e intensidad de las bajadas. Menos de 1,1 es mínimo y más de 5 es alto.", "LBGI: measures how often and how deep your lows are. Under 1.1 is minimal and over 5 is high."),
        Entry("Riesgo de hiperglucemia|High glucose risk", "HBGI: mide la frecuencia e intensidad de las subidas. Menos de 4,5 es bajo y 9 o más es alto.", "HBGI: measures how often and how high you rise. Under 4.5 is low and 9 or more is high."),
        Entry("A1c estimada|Estimated A1c", "Otra fórmula (estudio ADAG) para estimar la A1c desde el promedio. Puede diferir del GMI y del laboratorio.", "Another formula (ADAG study) to estimate A1c from the average. It can differ from GMI and from the lab."),
        Entry("Índice J|J-index", "Combina promedio y variabilidad en una cifra. Más bajo es mejor.", "Combines the average and variability in one figure. Lower is better."),
        Entry("Amplitud de oscilaciones|Swing amplitude", "MAGE: tamaño medio de las subidas y bajadas grandes. Más bajo significa menos altibajos.", "MAGE: average size of the large rises and falls. Lower means fewer ups and downs."),
        Entry("Diferencia entre días|Day-to-day difference", "MODD: cuánto cambia tu glucosa a la misma hora de un día al siguiente. Más bajo significa días más parecidos.", "MODD: how much your glucose differs at the same time from one day to the next. Lower means more alike days."),
        Entry("Subidas rápidas|Fast rises", "Veces que subió 30 mg/dL o más en 15 minutos.", "Times it rose 30 mg/dL or more within 15 minutes."),
        Entry("Bajadas rápidas|Fast falls", "Veces que bajó 30 mg/dL o más en 15 minutos.", "Times it fell 30 mg/dL or more within 15 minutes."),
        Entry("Cambio al amanecer|Dawn change", "Cuánto cambia de media entre las 3 y las 7 de la mañana. Una subida puede deberse al fenómeno del alba.", "The average change between 3 and 7 in the morning. A rise may be the dawn phenomenon."),
        Entry("Día de la semana más alto|Highest weekday", "El día de la semana con el promedio más alto.", "The day of the week with the highest average."),
        Entry("Día de la semana más bajo|Lowest weekday", "El día de la semana con el promedio más bajo.", "The day of the week with the lowest average."),
        Entry("Mejor día|Best day", "El día con más tiempo en rango, contando solo días con al menos la mitad de los datos.", "The day with the most time in range, counting only days with at least half of their data."),
        Entry("Día más difícil|Hardest day", "El día con menos tiempo en rango, contando solo días con al menos la mitad de los datos.", "The day with the least time in range, counting only days with at least half of their data."),
        Entry("Promedio vs.|Average vs.", "Diferencia del promedio frente al periodo anterior de igual duración.", "How the average differs from the previous period of the same length."),
        Entry("En rango vs.|In range vs.", "Puntos de tiempo en rango ganados (+) o perdidos (-) frente al periodo anterior.", "Time-in-range points gained (+) or lost (-) against the previous period."),
        Entry("Día a día|Day by day", "Cada fila es un día: promedio y tiempo en rango, lectura mínima y máxima, episodios bajos y altos, y qué parte del día tiene datos.", "Each row is a day: average and time in range, lowest and highest reading, low and high episodes, and how much of the day has data."),
    )

    fun explain(name: String): String? {
        val wanted = name.removePrefix("● ")
        var best: Entry? = null
        var length = 0
        for (entry in entries) for (start in entry.names.split('|'))
            if (start.length > length && wanted.startsWith(start)) { best = entry; length = start.length }
        return best?.let { L.t(it.es, it.en) }
    }
}
