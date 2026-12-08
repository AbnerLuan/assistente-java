package br.com.confirmia.assistente.atendimento;

import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.atendimento.indicadores.CalculoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.indicadores.SemRespostaAgora;
import br.com.confirmia.assistente.atendimento.painel.ResumoDosNumeros;
import br.com.confirmia.assistente.atendimento.retomada.NumerosDasRetomadas;
import br.com.confirmia.assistente.atendimento.retomada.PropriedadesDaRetomada;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os números da promessa do Deu Retorno para o Início do painel do cliente (spec P, D7): a mesma conta dos indicadores da spec 15 ({@link CalculoDosIndicadores}, sob o RLS),
 * sem SQL novo de agregação, e só números: nunca telefone, nome de contato nem {@code jid}. Retomadas e próximos passos (agenda) vêm da spec V e ficam {@code null} com a chave
 * da retomada ({@code assistente.retomada.ativo}) ou a do próximo passo ({@code assistente.proximo-passo.ativo}) desligada (a tela diz "em breve").
 */
@Component
@NoPerfilAtendimento
public class NumerosDaPromessa {

	/**
	 * Os números de um período; {@code foraDoHorario} são as conversas respondidas fora do horário (o "aha" do Início), {@code null} quando nenhum número ativo do cliente tem horário
	 * configurado (sem horário, tudo contaria como fora e o destaque inflaria). {@code existe}: o período tem alguma conversa atendida; sem isso as comparações com ele não valem (a
	 * conta é nova, ou o período é anterior ao primeiro contato) e as telas dizem "Sem período anterior para comparar" (spec U5, U10).
	 */
	public record Periodos(long atendidas, @JsonProperty("fora_do_horario") @Nullable Long foraDoHorario,
			@JsonProperty("primeira_resposta_mediana_s") @Nullable Double primeiraRespostaMedianaS, boolean existe) {
	}

	/** O período da conta (datas ISO, o dia de hoje incluído). */
	public record Janela(String desde, String ate) {
	}

	/** O {@code retomadas} do Início (spec V, D8). */
	public record Retomadas(long enviadas, long responderam) {
	}

	/** O {@code proximos_passos} do Início (spec V, D13). */
	public record ProximosPassosDoInicio(@JsonProperty("pre_agendados") long preAgendados, long marcados) {
	}

	@JsonPropertyOrder({"periodo", "atendidas", "fora_do_horario", "primeira_resposta_mediana_s", "esperando_agora", "sem_resposta_agora",
			"passadas_para_a_equipe", "passadas_em_conversas", "ia_pausada_no_periodo", "anterior",
			"retomadas", "proximos_passos"})
	public record Inicio(Janela periodo, long atendidas, @JsonProperty("fora_do_horario") @Nullable Long foraDoHorario,
			@JsonProperty("primeira_resposta_mediana_s") @Nullable Double primeiraRespostaMedianaS, @JsonProperty("esperando_agora") long esperandoAgora,
			@JsonProperty("sem_resposta_agora") long semRespostaAgora, @JsonProperty("passadas_para_a_equipe") long passadasParaAEquipe,
			@JsonProperty("passadas_em_conversas") long passadasEmConversas,
			@JsonProperty("ia_pausada_no_periodo") boolean iaPausadaNoPeriodo, Periodos anterior,
			@Nullable Retomadas retomadas, @JsonProperty("proximos_passos") @Nullable ProximosPassosDoInicio proximosPassos) {
	}

	private final CalculoDosIndicadores calculo;
	private final SemRespostaAgora semResposta;
	private final JdbcClient jdbc;
	private final NumerosDasRetomadas numerosDasRetomadas;
	private final ProximosPassos proximosPassos;
	private final boolean retomadaAtiva;
	private final boolean proximoPassoAtivo;

	NumerosDaPromessa(CalculoDosIndicadores calculo, SemRespostaAgora semResposta, JdbcClient jdbc, NumerosDasRetomadas numerosDasRetomadas,
			ProximosPassos proximosPassos, PropriedadesDaRetomada retomada, PropriedadesDoProximoPasso proximoPasso) {
		this.calculo = calculo;
		this.semResposta = semResposta;
		this.jdbc = jdbc;
		this.numerosDasRetomadas = numerosDasRetomadas;
		this.proximosPassos = proximosPassos;
		this.retomadaAtiva = retomada.ativo();
		this.proximoPassoAtivo = proximoPasso.ativo();
	}

	/** Os números dos últimos {@code dias} dias (hoje incluído) e do período anterior de mesmo tamanho. */
	public Inicio inicio(int dias) {
		return inicio(dias, null);
	}

	/**
	 * Como {@link #inicio(int)}, só de um número quando {@code numeroId} vem (spec O, O7, CAO7.3: o seletor de número do Início; sem ele, a soma de todos). Num número só, as retomadas
	 * e os próximos passos ficam {@code null} (a tela os esconde): são contados pelo cliente, não por número.
	 */
	public Inicio inicio(int dias, @Nullable Long numeroId) {
		LocalDate hoje = calculo.hoje();
		var periodo = new Periodo(hoje.minusDays(dias - 1L), hoje);
		var comHorario = numerosComHorario();
		if (numeroId != null) {
			comHorario.removeIf(id -> id != numeroId.longValue());
		}
		var atual = calculo.totais(periodo, comHorario, numeroId);
		var anterior = calculo.totais(PeriodoDosIndicadores.anterior(periodo), comHorario, numeroId);
		long esperando = EsperandoAEquipe.contar(jdbc, numeroId);
		long semResposta = inteiro(this.semResposta.listar(numeroId, 1), "total");
		boolean contaOForaDoHorario = !comHorario.isEmpty();
		return new Inicio(new Janela(periodo.desde().toString(), periodo.ate().toString()), atendidas(atual), contaOForaDoHorario ? foraDoHorario(atual) : null,
				mediana(atual), esperando, semResposta, transferencias(atual), conversasTransferidas(atual),
				iaPausadaNoPeriodo(periodo, numeroId),
				new Periodos(atendidas(anterior), contaOForaDoHorario ? foraDoHorario(anterior) : null, mediana(anterior), atendidas(anterior) > 0),
				numeroId == null ? retomadas(periodo) : null,
				numeroId == null ? proximosPassos(periodo) : null);
	}

	private @Nullable Retomadas retomadas(Periodo periodo) {
		if (!retomadaAtiva) {
			return null;
		}
		var limites = PeriodoDosIndicadores.limites(periodo);
		var contagem = numerosDasRetomadas.contar(limites.inicio(), limites.fim());
		return new Retomadas(contagem.enviadas(), contagem.responderam());
	}

	/**
	 * Verdadeiro quando todos os números ativos de atendimento do filtro estão em {@code desligado} e sem mudança de configuração desde antes do período (qualquer troca de modo atualiza
	 * {@code atualizado_em}): o período inteiro esteve pausado. Na dúvida, falso: nunca se afirma pausa sem prova (spec X lote 3, DXL3.6).
	 */
	private boolean iaPausadaNoPeriodo(Periodo periodo, @Nullable Long numeroId) {
		var sql = "SELECT count(*) AS total, count(*) FILTER (WHERE c.modo = 'desligado' AND c.atualizado_em < ?) AS pausados "
				+ "FROM atendimento_config c JOIN numero n ON n.id = c.numero_id WHERE n.ativo AND c.papel = 'atendimento'";
		var consulta = jdbc.sql(sql + (numeroId == null ? "" : " AND n.id = ?")).param(PeriodoDosIndicadores.limites(periodo).inicio());
		if (numeroId != null) {
			consulta = consulta.param(numeroId);
		}
		long[] contagem = consulta.query((rs, i) -> new long[]{rs.getLong("total"), rs.getLong("pausados")}).single();
		return contagem[0] > 0 && contagem[0] == contagem[1];
	}

	private @Nullable ProximosPassosDoInicio proximosPassos(Periodo periodo) {
		if (!proximoPassoAtivo) {
			return null;
		}
		var limites = PeriodoDosIndicadores.limites(periodo);
		var contagem = proximosPassos.contar(limites.inicio(), limites.fim());
		return new ProximosPassosDoInicio(contagem.preAgendados(), contagem.marcados());
	}

	/**
	 * Os números ativos do cliente com ao menos uma faixa de horário (o {@code horario_json} guarda as faixas como listas de pares). Só eles entram na conta do fora do horário
	 * (um número sem horário contaria tudo como fora); o destaque só some quando nenhum número ativo tem horário.
	 */
	private Set<Long> numerosComHorario() {
		return jdbc.sql("SELECT c.numero_id, c.horario_json FROM atendimento_config c JOIN numero n ON n.id = c.numero_id WHERE n.ativo")
				.query((rs, n) -> new Object[]{rs.getLong(1), rs.getString(2)}).list().stream()
				.filter(l -> !ResumoDosNumeros.semHorario((String) l[1]))
				.map(l -> (Long) l[0]).collect(Collectors.toSet());
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> grupo(Map<String, Object> totais, String chave) {
		return (Map<String, Object>) Objects.requireNonNull(totais.get(chave), chave);
	}

	private static long inteiro(Map<String, Object> mapa, String chave) {
		return ((Number) Objects.requireNonNull(mapa.get(chave), chave)).longValue();
	}

	private static long atendidas(Map<String, Object> totais) {
		return inteiro(grupo(totais, "volume"), "conversas_atendidas");
	}

	private static long foraDoHorario(Map<String, Object> totais) {
		return inteiro(grupo(totais, "fora_do_horario"), "conversas");
	}

	private static long transferencias(Map<String, Object> totais) {
		return inteiro(grupo(totais, "transferencias"), "total");
	}

	private static long conversasTransferidas(Map<String, Object> totais) {
		return inteiro(grupo(totais, "transferencias"), "conversas");
	}

	@SuppressWarnings("unchecked")
	private static @Nullable Double mediana(Map<String, Object> totais) {
		var primeira = (Map<String, Object>) Objects.requireNonNull(grupo(totais, "tempos").get("primeira_resposta"));
		return primeira.get("mediana_s") instanceof Number n ? n.doubleValue() : null;
	}
}
