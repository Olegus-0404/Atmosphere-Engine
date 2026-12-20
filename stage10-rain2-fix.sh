#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

cd "$HOME/Atmosphere-Engine"

if [ "$(git branch --show-current)" != "stage10" ]; then
  echo "Остановлено: нужна ветка stage10."
  exit 1
fi

if [ -n "$(git status --porcelain)" ]; then
  echo "Остановлено: рабочая папка не чистая. Сначала сохрани свои изменения."
  git status --short
  exit 1
fi


python - <<'PY'
from pathlib import Path

p = Path("app/src/main/java/com/atmosphere/engine/gl/RainSimulation.kt")
s = p.read_text(encoding="utf-8")

def replace_once(old, new, label):
    global s
    count = s.count(old)
    if count != 1:
        raise SystemExit(f"Остановлено: не найден единственный фрагмент «{label}» (найдено: {count}). Файл не будет записан.")
    s = s.replace(old, new, 1)

def replace_all(old, new, label):
    global s
    count = s.count(old)
    if count < 1:
        raise SystemExit(f"Остановлено: не найден фрагмент «{label}».")
    s = s.replace(old, new)

def replace_all(old, new, label):
    global s
    count = s.count(old)
    if count < 1:
        raise SystemExit(f"Остановлено: не найден фрагмент «{label}».")
    s = s.replace(old, new)

replace_once(
    "import android.graphics.Paint\n",
    "import android.graphics.Paint\nimport android.graphics.Path\n",
    "импорт Path"
)

replace_once(
    "        var trailTimer = 0f\n    }",
    "        var trailTimer = 0f\n        var shapePhase = 0f\n    }",
    "параметр формы капли"
)

replace_once(
    "        d.threshold = thresholdDp * unit\n        d.growth = 0.25f + random.nextFloat() * 0.6f\n        return d",
    "        d.threshold = thresholdDp * unit\n        d.growth = 0.25f + random.nextFloat() * 0.6f\n        d.shapePhase = random.nextFloat() * 6.2831855f\n        return d",
    "случайная форма новых капель"
)

replace_once(
    "                t.alpha = 0.55f + random.nextFloat() * 0.35f\n                trails += t",
    "                t.alpha = 0.55f + random.nextFloat() * 0.35f\n                t.shapePhase = d.shapePhase + (random.nextFloat() - 0.5f) * 0.7f\n                trails += t",
    "форма следов"
)

replace_all(
    "                d.phase = random.nextFloat() * 6.283f\n                sliders += d",
    "                d.phase = random.nextFloat() * 6.283f\n                d.shapePhase = random.nextFloat() * 6.2831855f\n                sliders += d",
    "форма новых стекающих капель"
)

replace_once(
"""        for (s in statics) {
            bump(canvas, s.x * inv, s.y * inv, s.r * inv, 1f, amplitude(s.r))
        }
        for (t in trails) {
            bump(canvas, t.x * inv, t.y * inv, t.r * inv, 1f, amplitude(t.r) * t.alpha)
        }
        for (d in sliders) {
            bump(canvas, d.x * inv, d.y * inv, d.r * inv, 1.3f, amplitude(d.r))
        }""",
"""        for (s in statics) {
            bump(canvas, s.x * inv, s.y * inv, s.r * inv, 0.92f, amplitude(s.r), s.shapePhase)
        }
        for (t in trails) {
            bump(canvas, t.x * inv, t.y * inv, t.r * inv, 1.12f, amplitude(t.r) * t.alpha, t.shapePhase)
        }
        for (d in sliders) {
            bump(canvas, d.x * inv, d.y * inv, d.r * inv, 1.42f, amplitude(d.r), d.shapePhase)
        }""",
    "отрисовка деформируемых капель"
)

old = """    private fun bump(
        canvas: Canvas,
        x: Float,
        y: Float,
        r: Float,
        stretch: Float,
        amount: Float
    ) {
        if (r < 0.3f || amount <= 0f) return
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(r, r * stretch)
        bumpPaint.alpha = (amount * 255f).toInt().coerceIn(0, 255)
        canvas.drawCircle(0f, 0f, 1f, bumpPaint)
        canvas.restore()
    }"""

new = """    private val dropPath = Path()

    /**
     * Строит асимметричный контур капли для карты высот.
     * GLSL-композитор продолжает получать ту же ALPHA_8 карту,
     * но градиент высоты теперь повторяет вытянутую форму капли,
     * а не идеальную окружность.
     */
    private fun bump(
        canvas: Canvas,
        x: Float,
        y: Float,
        r: Float,
        stretch: Float,
        amount: Float,
        phase: Float
    ) {
        if (r < 0.3f || amount <= 0f) return

        val lean = kotlin.math.sin(phase) * 0.13f
        val shoulder = 0.72f + kotlin.math.sin(phase * 1.7f) * 0.07f
        val tipX = kotlin.math.sin(phase * 0.73f) * 0.12f

        dropPath.reset()
        dropPath.moveTo(tipX, -1f)
        dropPath.cubicTo(-0.22f + lean, -0.96f, -shoulder, -0.58f, -0.88f, -0.12f)
        dropPath.cubicTo(-1.02f, 0.48f, -0.48f, 0.96f, tipX * 0.35f, 1f)
        dropPath.cubicTo(0.52f + lean, 0.94f, 1.00f, 0.40f, 0.87f - lean * 0.25f, -0.12f)
        dropPath.cubicTo(shoulder + lean, -0.60f, 0.24f + lean, -0.96f, tipX, -1f)
        dropPath.close()

        canvas.save()
        canvas.translate(x, y)
        canvas.scale(r, r * stretch)
        bumpPaint.alpha = (amount * 255f).toInt().coerceIn(0, 255)
        canvas.save()
        canvas.clipPath(dropPath)
        canvas.drawCircle(0f, 0f, 1f, bumpPaint)
        canvas.restore()
        canvas.restore()
    }"""

replace_once(old, new, "новая геометрия капли")
p.write_text(s, encoding="utf-8")
print("RainSimulation.kt обновлён: добавлены асимметричные капли и индивидуальная деформация контуров.")
PY

git diff --check
git add app/src/main/java/com/atmosphere/engine/gl/RainSimulation.kt
git commit -m "Rain 2.0: add asymmetric deformable droplet profiles"
git push -u origin stage10

echo
echo "Готово: ветка stage10 отправлена в GitHub."
echo "Проверь GitHub Actions. Не создавай тег v0.6.3, пока сборка не станет зелёной."
