package br.com.confirmia.assistente.agenda.api;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.RelatorioDeFaltas;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * O relatório Agenda › Faltas (AG5, DG5.12): {@code GET /api/cliente/agenda/faltas?de=&ate=}, só leitura (função {@code agenda}, ver). As datas são as do fuso da agenda, inclusivas, com até
 * 366 dias; com o portão fechado, 404. Total, atendidos, faltas, taxa e "sem registro" (passou sem ninguém marcar atendido nem falta; fora da taxa), no geral e por serviço.
 */
@RestController
@NoPerfilAtendimento
class FaltasDaAgendaController {

	static final String ROTA = "/api/cliente/agenda/faltas";
	/** O período do relatório vai até 366 dias de diferença. */
	static final int DIAS_MAXIMOS = 366;

	@JsonPropertyOrder({"servico_id", "nome", "total", "atendidos", "faltas", "sem_registro", "taxa"})
	record PorServicoOut(@JsonProperty("servico_id") @Nullable Long servicoId, String nome, int total, int atendidos, int faltas,
			@JsonProperty("sem_registro") int semRegistro, double taxa) {
	}

	@JsonPropertyOrder({"de", "ate", "total", "atendidos", "faltas", "sem_registro", "taxa", "por_servico"})
	record FaltasOut(String de, String ate, int total, int atendidos, int faltas, @JsonProperty("sem_registro") int semRegistro, double taxa,
			@JsonProperty("por_servico") List<PorServicoOut> porServico) {
	}

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;

	FaltasDaAgendaController(PortaoDaAgenda portao, ConsultasDaAgenda consultas) {
		this.portao = portao;
		this.consultas = consultas;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	FaltasOut faltas(HttpServletRequest requisicao) {
		portao.exigir();
		var erros = new Erros();
		LocalDate de = data(requisicao, erros, "de");
		LocalDate ate = data(requisicao, erros, "ate");
		if (de != null && ate != null) {
			if (ate.isBefore(de)) {
				erros.adicionar(Pydantic.loc("query", "ate"), "a data final não pode ser antes da inicial");
			}
			else if (ChronoUnit.DAYS.between(de, ate) > DIAS_MAXIMOS) {
				erros.adicionar(Pydantic.loc("query", "ate"), "o período passa de " + DIAS_MAXIMOS + " dias");
			}
		}
		erros.lancarSeHouver();
		long agendaId = consultas.agenda().idGravado();
		return saida(consultas.faltas(agendaId, Objects.requireNonNull(de), Objects.requireNonNull(ate)));
	}

	private static @Nullable LocalDate data(HttpServletRequest requisicao, Erros erros, String nome) {
		String bruto = requisicao.getParameter(nome);
		if (bruto == null) {
			Pydantic.faltando(erros, Pydantic.loc("query", nome));
			return null;
		}
		return CalendarioJson.dataDeTexto(erros, Pydantic.loc("query", nome), bruto);
	}

	private static FaltasOut saida(RelatorioDeFaltas r) {
		var servicos = r.porServico().stream()
				.map(s -> new PorServicoOut(s.servicoId(), s.nome(), s.total(), s.atendidos(), s.faltas(), s.semRegistro(), s.taxa())).toList();
		return new FaltasOut(r.de().toString(), r.ate().toString(), r.total(), r.atendidos(), r.faltas(), r.semRegistro(), r.taxa(), servicos);
	}
}
