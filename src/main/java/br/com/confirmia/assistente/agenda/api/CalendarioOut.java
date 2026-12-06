package br.com.confirmia.assistente.agenda.api;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** As respostas de forma fixa do calendário (spec AG3): o JSON é o mesmo de sempre ({@code snake_case}, ordem das chaves), agora declarado nos tipos. */
final class CalendarioOut {

	private CalendarioOut() {
	}

	@JsonPropertyOrder({"id", "tipo", "nome"})
	record RecursoOut(long id, String tipo, String nome) {
	}

	@JsonPropertyOrder({"id", "nome"})
	record ServicoDoCompromissoOut(long id, String nome) {
	}

	/** {@code faltas_12_meses}: as faltas da conversa nos últimos 12 meses (AG5, DG5.12); 0 sem conversa. */
	@JsonPropertyOrder({"nome", "telefone", "conversa_id", "faltas_12_meses"})
	record ContatoOut(String nome, @Nullable String telefone, @JsonProperty("conversa_id") @Nullable Long conversaId,
			@JsonProperty("faltas_12_meses") int faltas12Meses) {
	}

	@JsonPropertyOrder({"id", "inicio", "fim", "data_local", "hora_local", "hora_fim_local", "situacao", "origem", "encaixe", "servico", "titulo", "contato",
			"recursos", "observacao",
			"pendente_ate", "acoes"})
	record CompromissoOut(long id, String inicio, String fim, @JsonProperty("data_local") String dataLocal, @JsonProperty("hora_local") String horaLocal,
			@JsonProperty("hora_fim_local") String horaFimLocal, String situacao, String origem, boolean encaixe, @Nullable ServicoDoCompromissoOut servico,
			@Nullable String titulo,
			ContatoOut contato, List<RecursoOut> recursos, @Nullable String observacao, @JsonProperty("pendente_ate") @Nullable String pendenteAte,
			List<String> acoes) {
	}

	@JsonPropertyOrder({"id", "recurso_id", "inicio", "fim", "motivo", "origem"})
	record BloqueioOut(long id, @JsonProperty("recurso_id") @Nullable Long recursoId, String inicio, String fim, @Nullable String motivo, String origem) {
	}

	@JsonPropertyOrder({"inicio", "fim", "data_local", "hora_local", "recursos", "texto"})
	record HorarioOut(String inicio, String fim, @JsonProperty("data_local") String dataLocal, @JsonProperty("hora_local") String horaLocal,
			List<RecursoOut> recursos, String texto) {
	}

	@JsonPropertyOrder({"compromisso_id", "inicio", "fim", "hora_local", "contato_nome", "servico_nome", "recurso_nome"})
	record ConflitoOut(@JsonProperty("compromisso_id") long compromissoId, String inicio, String fim, @JsonProperty("hora_local") String horaLocal,
			@JsonProperty("contato_nome") String contatoNome, @JsonProperty("servico_nome") @Nullable String servicoNome,
			@JsonProperty("recurso_nome") String recursoNome) {
	}

	@JsonPropertyOrder({"fim", "recursos", "conflitos", "avisos"})
	record PreviaOut(String fim, List<RecursoOut> recursos, List<ConflitoOut> conflitos, List<String> avisos) {
	}

	@JsonPropertyOrder({"id", "inicio", "hora_local", "data_local", "contato_nome", "servico_nome"})
	record PendenteOut(long id, String inicio, @JsonProperty("hora_local") String horaLocal, @JsonProperty("data_local") String dataLocal,
			@JsonProperty("contato_nome") String contatoNome, @JsonProperty("servico_nome") @Nullable String servicoNome) {
	}

	@JsonPropertyOrder({"total", "itens"})
	record PendentesOut(int total, List<PendenteOut> itens) {
	}

	@JsonPropertyOrder({"data", "ativa", "modo_ia", "total", "confirmados", "sem_confirmacao", "pendentes", "marcados_pela_ia_7_dias"})
	record HojeOut(String data, boolean ativa, @JsonProperty("modo_ia") String modoIa, int total, int confirmados,
			@JsonProperty("sem_confirmacao") int semConfirmacao, PendentesOut pendentes,
			@JsonProperty("marcados_pela_ia_7_dias") int marcadosPelaIa7Dias) {
	}

	@JsonPropertyOrder({"compromisso", "aviso"})
	record CancelamentoOut(CompromissoOut compromisso, @Nullable String aviso) {
	}

	@JsonPropertyOrder({"compromissos"})
	record PreviaDoBloqueioOut(List<CompromissoOut> compromissos) {
	}

	@JsonPropertyOrder({"fuso", "ativa", "modo_ia", "passo_min", "expediente"})
	record DadosDaAgendaOut(String fuso, boolean ativa, @JsonProperty("modo_ia") String modoIa, @JsonProperty("passo_min") int passoMin,
			Map<String, Object> expediente) {
	}

	/** {@code ativo} é falso para o recurso desativado que ainda tem compromisso no período: a coluna segue na grade (marcada como inativa). */
	@JsonPropertyOrder({"id", "tipo", "nome", "ordem", "expediente", "ativo"})
	record RecursoDoCalendarioOut(long id, String tipo, String nome, int ordem, @Nullable Map<String, Object> expediente, boolean ativo) {
	}

	@JsonPropertyOrder({"id", "nome", "duracao_min", "recurso_ids"})
	record ServicoDoCalendarioOut(long id, String nome, @JsonProperty("duracao_min") int duracaoMin, @JsonProperty("recurso_ids") List<Long> recursoIds) {
	}

	@JsonPropertyOrder({"agenda", "recursos", "servicos", "pode_configurar", "pode_avisar_contato", "pode_abrir_conversa", "hoje"})
	record CalendarioDaAgendaOut(DadosDaAgendaOut agenda, List<RecursoDoCalendarioOut> recursos, List<ServicoDoCalendarioOut> servicos,
			@JsonProperty("pode_configurar") boolean podeConfigurar, @JsonProperty("pode_avisar_contato") boolean podeAvisarContato,
			@JsonProperty("pode_abrir_conversa") boolean podeAbrirConversa, String hoje) {
	}
}
