package br.com.confirmia.assistente.atendimento.agenda;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.AgendaDoNumero;

/**
 * A agenda dentro de um pedido à IA (AG4): quem é a conversa, o modo efetivo (já com a regra dos faltosos), a chave de idempotência do pedido, os blocos que vão ao modelo e o que o laço
 * já fez (chamadas de ferramenta, efeitos, custo). Vive só durante um pedido, numa thread só.
 */
public final class SessaoDaAgenda {

	/** A marcação que este pedido já fez: só uma por mensagem do contato (DG4.6). */
	record Marcacao(long compromissoId, long servicoId, java.time.Instant inicio) {
	}

	private final AgendaDoNumero agenda;
	private final long conversaId;
	private final long numeroId;
	private final String jid;
	private final String pedidoId;
	private final boolean sombra;
	private final boolean sugere;
	private final String chave;
	private final String bloco;
	private final String regras;
	private final int regrasVersao;
	private final List<Map<String, Object>> efeitos = new java.util.concurrent.CopyOnWriteArrayList<>();
	private int chamadasDeFerramenta;
	private int voltas;
	private double custoUsd;
	private @Nullable Marcacao marcacao;

	SessaoDaAgenda(AgendaDoNumero agenda, long conversaId, long numeroId, String jid, String pedidoId, boolean sombra, boolean sugere, String chave,
			String bloco,
			String regras, int regrasVersao) {
		this.agenda = agenda;
		this.conversaId = conversaId;
		this.numeroId = numeroId;
		this.jid = jid;
		this.pedidoId = pedidoId;
		this.sombra = sombra;
		this.sugere = sugere;
		this.chave = chave;
		this.bloco = bloco;
		this.regras = regras;
		this.regrasVersao = regrasVersao;
	}

	AgendaDoNumero agenda() {
		return agenda;
	}

	long conversaId() {
		return conversaId;
	}

	long numeroId() {
		return numeroId;
	}

	/** O jid da conversa do pedido. */
	public String jid() {
		return jid;
	}

	String pedidoId() {
		return pedidoId;
	}

	boolean sombra() {
		return sombra;
	}

	boolean sugere() {
		return sugere;
	}

	String chave() {
		return chave;
	}

	/** O bloco {@code <agenda>} do conteúdo do usuário. */
	public String bloco() {
		return bloco;
	}

	/** O texto das regras da agenda publicadas (vai no {@code system}, sem cache). */
	public String regras() {
		return regras;
	}

	int regrasVersao() {
		return regrasVersao;
	}

	int chamadasDeFerramenta() {
		return chamadasDeFerramenta;
	}

	void contouChamada() {
		chamadasDeFerramenta++;
	}

	int voltas() {
		return voltas;
	}

	void contouVolta(double custo) {
		voltas++;
		custoUsd += custo;
	}

	double custoUsd() {
		return custoUsd;
	}

	@Nullable
	Marcacao marcacao() {
		return marcacao;
	}

	void marcou(Marcacao nova) {
		this.marcacao = nova;
	}

	void registrarEfeito(String acao, long compromissoId, @Nullable Long eventoId, boolean simulado) {
		var e = new LinkedHashMap<String, Object>();
		e.put("acao", acao);
		e.put("compromisso_id", compromissoId);
		e.put("evento_id", eventoId);
		e.put("simulado", simulado);
		efeitos.add(e);
	}

	List<Map<String, Object>> efeitos() {
		return efeitos;
	}
}
