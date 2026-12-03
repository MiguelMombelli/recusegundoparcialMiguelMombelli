# Nota de decisión
- Decisión: la ficha ya no guarda una copia de `Robot`; `PanelState` guarda `selectedId` y deriva `detail` y `visibleRows` de la ronda completa.
- Síntoma que la motivó: después de actualizar, la ficha podía seguir mostrando sector y batería viejos.
- Prueba 1. Entrada: ronda A, ficha G1-02 abierta. Acción: simulador en B y «Actualizar flota». Observado: la ficha muestra Ascensor, 22 %.
- Prueba 2. Entrada: copia de A, simulador en `invalida`. Acción: «Actualizar flota» y reabrir la app. Observado: rechazo por AMR-03 con 145 %; se conservan las 3 unidades de A.
- Evidencia en `capturas/`.
