package com.example.chesscoach

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.PieceType
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import java.util.concurrent.Executors
import kotlin.math.abs

object Engine {
    private val value = mapOf(
        PieceType.PAWN to 100, PieceType.KNIGHT to 320, PieceType.BISHOP to 330,
        PieceType.ROOK to 500, PieceType.QUEEN to 900, PieceType.KING to 0
    )

    private fun eval(b: Board): Int {
        var s = 0
        for (sq in Square.values()) {
            if (sq == Square.NONE) continue
            val p = b.getPiece(sq)
            if (p == Piece.NONE) continue
            val t = p.pieceType
            var x = value[t] ?: 0
            if (t != PieceType.KING) x += 12 - (abs(2 * sq.file.ordinal - 7) + abs(2 * sq.rank.ordinal - 7))
            s += if (p.pieceSide == Side.WHITE) x else -x
        }
        return s
    }

    private fun order(b: Board, moves: List<Move>): List<Move> = moves.sortedByDescending {
        val cap = b.getPiece(it.to)
        if (cap != Piece.NONE) 10 + (value[cap.pieceType] ?: 0) / 100 else 0
    }

    private fun search(b: Board, depth: Int, a: Int, beta: Int): Int {
        if (b.isMated) return -100000 - depth
        if (b.isDraw || b.isStaleMate) return 0
        if (depth == 0) return if (b.sideToMove == Side.WHITE) eval(b) else -eval(b)
        var alpha = a
        for (m in order(b, b.legalMoves())) {
            b.doMove(m)
            val sc = -search(b, depth - 1, -beta, -alpha)
            b.undoMove()
            if (sc >= beta) return beta
            if (sc > alpha) alpha = sc
        }
        return alpha
    }

    fun best(b: Board, depth: Int = 3): Move? {
        var best: Move? = null
        var alpha = -1000000
        for (m in order(b, b.legalMoves())) {
            b.doMove(m)
            val sc = -search(b, depth - 1, -1000000, -alpha)
            b.undoMove()
            if (best == null || sc > alpha) { alpha = sc; best = m }
        }
        return best
    }
}

class BoardView(ctx: Context) : View(ctx) {
    var board = Board()
    var flipped = false
    var selected: Square? = null
    var hint: Move? = null
    var onTap: (Square) -> Unit = {}

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; style = Paint.Style.STROKE; color = Color.BLACK
    }
    private val sq = Paint()
    private val glyph = mapOf(
        PieceType.KING to "\u265A", PieceType.QUEEN to "\u265B", PieceType.ROOK to "\u265C",
        PieceType.BISHOP to "\u265D", PieceType.KNIGHT to "\u265E", PieceType.PAWN to "\u265F"
    )

    override fun onMeasure(w: Int, h: Int) {
        val s = MeasureSpec.getSize(w)
        setMeasuredDimension(s, s)
    }

    private fun squareAt(c: Int, r: Int): Square {
        val file = if (flipped) 7 - c else c
        val rank = if (flipped) r else 7 - r
        return Square.values()[rank * 8 + file]
    }

    override fun onDraw(canvas: Canvas) {
        val s = width / 8f
        fill.textSize = s * 0.8f
        stroke.textSize = s * 0.8f
        stroke.strokeWidth = s * 0.03f
        for (r in 0..7) for (c in 0..7) {
            val q = squareAt(c, r)
            val dark = (q.file.ordinal + q.rank.ordinal) % 2 == 0
            sq.color = if (dark) Color.rgb(118, 150, 86) else Color.rgb(238, 238, 210)
            if (q == selected) sq.color = Color.rgb(246, 246, 105)
            if (hint != null && (q == hint!!.from || q == hint!!.to)) sq.color = Color.rgb(100, 180, 255)
            val x = c * s; val y = r * s
            canvas.drawRect(x, y, x + s, y + s, sq)
            val p = board.getPiece(q)
            if (p != Piece.NONE) {
                val g = (glyph[p.pieceType] ?: "") + "\uFE0E"
                fill.color = if (p.pieceSide == Side.WHITE) Color.WHITE else Color.BLACK
                canvas.drawText(g, x + s / 2, y + s * 0.78f, fill)
                if (p.pieceSide == Side.WHITE) canvas.drawText(g, x + s / 2, y + s * 0.78f, stroke)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val s = width / 8f
            val c = (e.x / s).toInt().coerceIn(0, 7)
            val r = (e.y / s).toInt().coerceIn(0, 7)
            onTap(squareAt(c, r))
        }
        return true
    }
}

class MainActivity : Activity() {
    private lateinit var boardView: BoardView
    private lateinit var advice: TextView
    private val board = Board()
    private val pool = Executors.newSingleThreadExecutor()
    private var gen = 0
    private var played = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 48, 24, 24) }
        advice = TextView(this).apply { textSize = 18f; setPadding(0, 0, 0, 24); minLines = 3 }
        boardView = BoardView(this)
        boardView.board = board
        boardView.onTap = { onSquare(it) }
        val row = LinearLayout(this)
        fun btn(t: String, a: () -> Unit) = Button(this).apply {
            text = t; setOnClickListener { a() }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(btn("Undo") {
            if (played > 0) { board.undoMove(); played--; boardView.selected = null; refresh() }
        })
        row.addView(btn("Flip") { boardView.flipped = !boardView.flipped; boardView.invalidate() })
        row.addView(btn("New") {
            while (played > 0) { board.undoMove(); played-- }
            boardView.selected = null; refresh()
        })
        root.addView(advice)
        root.addView(boardView)
        root.addView(row)
        setContentView(root)
        refresh()
    }

    private fun onSquare(q: Square) {
        val sel = boardView.selected
        val p = board.getPiece(q)
        val mine = p != Piece.NONE && p.pieceSide == board.sideToMove
        if (sel == null) {
            if (mine) boardView.selected = q
        } else if (mine) {
            boardView.selected = q
        } else {
            val m = board.legalMoves().firstOrNull {
                it.from == sel && it.to == q &&
                    (it.promotion == Piece.NONE || it.promotion.pieceType == PieceType.QUEEN)
            }
            boardView.selected = null
            if (m != null) { board.doMove(m); played++; refresh(); return }
        }
        boardView.invalidate()
    }

    private fun refresh() {
        boardView.hint = null
        boardView.invalidate()
        val side = if (board.sideToMove == Side.WHITE) "White" else "Black"
        if (board.isMated) {
            advice.text = "Checkmate! ${if (side == "White") "Black" else "White"} wins."; return
        }
        if (board.isDraw || board.isStaleMate) { advice.text = "Game drawn."; return }
        advice.text = "$side to move. Thinking..."
        val my = ++gen
        val copy = board.clone()
        pool.execute {
            val m = Engine.best(copy)
            runOnUiThread {
                if (my != gen || m == null) return@runOnUiThread
                val name = board.getPiece(m.from).pieceType.name.lowercase()
                boardView.hint = m
                boardView.invalidate()
                advice.text = "$side: move your $name from ${m.from.value().lowercase()} to ${m.to.value().lowercase()}"
            }
        }
    }
}
