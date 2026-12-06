package br.com.confirmia.assistente.agenda.api;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.ConfiguracaoDaAgenda;
import br.com.confirmia.assistente.agenda.ConsultaDeHorarios;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.MotorDeHorarios;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.VisaoDaConfiguracao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * As leituras do calendário da agenda no painel do cliente (spec AG3): a agenda e o que a tela precisa para montar a grade, os compromissos e bloqueios de um período, os horários que o motor
 * sugere à equipe e os números do Início. Todas em {@code agenda} (ver); com o portão fechado, 404 (DAG2.4). Instantes saem com o deslocamento do fuso da agenda (DAG3.3).
 */
@RestController
@NoPerfilAtendimento
class CalendarioDaAgendaController {

	private static final String BASE = "/api/cliente/agenda";
	private static final long MAIOR_ID = Long.MAX_VALUE;
	/** DAG3.18: o período das leituras vai até 31 dias de diferença. */
	static final int DIAS_MAXIMOS_DA_LEITURA = 31;
	/** DAG3.6: até 8 sugestões do motor para o dia escolhido. */
	static final int SUGESTOES = 8;

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final ConfiguracaoDaAgenda configuracao;
	private final MotorDeHorarios motor;
	private final Permissoes permissoes;
	private final Clock relogio;

	CalendarioDaAgendaController(PortaoDaAgenda portao, ConsultasDaAgenda consultas, ConfiguracaoDaAgenda configuracao, MotorDeHorarios motor,
			Permissoes permissoes, Clock relogio) {
		this.portao = portao;
		this.consultas = consultas;
		this.configuracao = configuracao;
		this.motor = motor;
		this.permissoes = permissoes;
		this.relogio = relogio;
	}

	static Map<String, String> funcoes(Permissoes permissoes, Sessao sessao) {
		return sessao.dono() ? permissoes.doMaster() : permissoes.efetivas(sessao.usuarioId());
	}

	@GetMapping(BASE)
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	Object obter(HttpServletRequest requisicao) {
		portao.exigir();
		// Como abrir a configuração (DAG2.5): garante a agenda padrão, idempotente; quem só vê o calendário também chega aqui antes de alguém configurar
		configuracao.garantirPadrao();
		VisaoDaConfiguracao visao = consultas.configuracao();
		Agenda agenda = visao.agenda();
		Map<String, String> funcoes = funcoes(permissoes, (Sessao) Objects.requireNonNull(requisicao.getAttribute(Sessao.ATRIBUTO)));
		// O recurso desativado que ainda tem compromisso na janela segue na lista (marcado inativo): sem ele a coluna e os compromissos sumiriam da grade
		var inativosEmUso = Set.copyOf(consultas.recursosInativosComCompromisso());
		var recursos = visao.recursos().stream().filter(r -> r.recurso().ativo() || inativosEmUso.contains(r.recurso().id()))
				.map(r -> new CalendarioOut.RecursoDoCalendarioOut(Objects.requireNonNull(r.recurso().id()), r.recurso().tipo().valor(), r.recurso().nome(),
						r.recurso().ordem(),
						r.recurso().expedienteJson() == null ? null : ConfiguracaoDaAgendaJson.expediente(r.recurso().expedienteJson()), r.recurso().ativo()))
				.toList();
		var servicos = visao.servicos().stream().filter(s -> s.servico().ativo())
				.map(s -> new CalendarioOut.ServicoDoCalendarioOut(Objects.requireNonNull(s.servico().id()),
						s.servico().nome(), s.servico().duracaoMin(), s.servico().recursoIds()))
				.toList();
		return new CalendarioOut.CalendarioDaAgendaOut(
				new CalendarioOut.DadosDaAgendaOut(agenda.fuso(), agenda.ativa(), agenda.modoIa(), agenda.passoMin(),
						ConfiguracaoDaAgendaJson.expediente(agenda.expedienteJson())),
				recursos, servicos,
				"editar".equals(funcoes.get("cliente_config")),
				"editar".equals(funcoes.get(PortaoDaAgenda.FUNCAO)) && "editar".equals(funcoes.get("atendimento_envio")),
				funcoes.containsKey("atendimento_conversas"), relogio.instant().atZone(ZoneId.of(agenda.fuso())).toLocalDate().toString());
	}

	@GetMapping(BASE + "/compromissos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	Object compromissos(HttpServletRequest requisicao) {
		portao.exigir();
		var erros = new Erros();
		Long conversaId = Pydantic.inteiroDaConsulta(requisicao, erros, "conversa_id", 1, MAIOR_ID);
		if (conversaId != null && erros.vazio()) {
			Agenda agenda = consultas.agenda();
			ZoneId fuso = ZoneId.of(agenda.fuso());
			var agora = relogio.instant();
			var daConversa = consultas.compromissosDaConversa(conversaId);
			var faltasDaConversa = faltas(daConversa, fuso, agora);
			return daConversa.stream().map(c -> CalendarioJson.compromisso(c, fuso, agora, faltasDaConversa)).toList();
		}
		LocalDate[] periodo = periodo(requisicao, erros);
		Long recursoId = Pydantic.inteiroDaConsulta(requisicao, erros, "recurso_id", 1, MAIOR_ID);
		Boolean cancelados = Pydantic.booleanoDaConsulta(requisicao, erros, "cancelados");
		erros.lancarSeHouver();
		Agenda agenda = consultas.agenda();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		var agora = relogio.instant();
		var doPeriodo = consultas.compromissos(periodo[0], periodo[1], recursoId, Boolean.TRUE.equals(cancelados));
		var faltasDoPeriodo = faltas(doPeriodo, fuso, agora);
		return doPeriodo.stream().map(c -> CalendarioJson.compromisso(c, fuso, agora, faltasDoPeriodo)).toList();
	}

	/** As faltas dos últimos 12 meses de cada conversa dos compromissos (uma consulta só): o cartão mostra "2 faltas nos últimos 12 meses". */
	private Map<Long, Integer> faltas(List<CompromissoVisto> compromissos, ZoneId fuso, Instant agora) {
		var conversas = compromissos.stream().map(v -> v.compromisso().conversaId()).filter(Objects::nonNull).distinct().toList();
		return consultas.faltasPorConversa(conversas, agora.atZone(fuso).minusMonths(12).toInstant());
	}

	@GetMapping(BASE + "/bloqueios")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	List<CalendarioOut.BloqueioOut> bloqueios(HttpServletRequest requisicao) {
		portao.exigir();
		var erros = new Erros();
		LocalDate[] periodo = periodo(requisicao, erros);
		erros.lancarSeHouver();
		ZoneId fuso = ZoneId.of(consultas.agenda().fuso());
		return consultas.bloqueios(periodo[0], periodo[1]).stream().map(b -> CalendarioJson.bloqueio(b, fuso)).toList();
	}

	/** {@code de} e {@code ate} (datas no fuso da agenda, inclusivas), com {@code ate - de} até 31 dias (DAG3.18); o erro de cada um sai com o nome dele na query. */
	private static LocalDate[] periodo(HttpServletRequest requisicao, Erros erros) {
		LocalDate de = dataDaConsulta(requisicao, erros, "de");
		LocalDate ate = dataDaConsulta(requisicao, erros, "ate");
		if (de != null && ate != null) {
			if (ate.isBefore(de)) {
				erros.adicionar(Pydantic.loc("query", "ate"), "a data final não pode ser antes da inicial");
			}
			else if (ChronoUnit.DAYS.between(de, ate) > DIAS_MAXIMOS_DA_LEITURA) {
				erros.adicionar(Pydantic.loc("query", "ate"), "o período passa de " + DIAS_MAXIMOS_DA_LEITURA + " dias");
			}
		}
		return new LocalDate[]{de, ate};
	}

	private static @Nullable LocalDate dataDaConsulta(HttpServletRequest requisicao, Erros erros, String nome) {
		String bruto = requisicao.getParameter(nome);
		if (bruto == null) {
			Pydantic.faltando(erros, Pydantic.loc("query", nome));
			return null;
		}
		return CalendarioJson.dataDeTexto(erros, Pydantic.loc("query", nome), bruto);
	}

	@GetMapping(BASE + "/horarios")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	List<CalendarioOut.HorarioOut> horarios(HttpServletRequest requisicao) {
		portao.exigir();
		var erros = new Erros();
		Long servicoId = Pydantic.inteiroDaConsulta(requisicao, erros, "servico_id", 1, MAIOR_ID);
		if (servicoId == null && erros.vazio()) {
			Pydantic.faltando(erros, Pydantic.loc("query", "servico_id"));
		}
		LocalDate data = dataDaConsulta(requisicao, erros, "data");
		Long recursoId = Pydantic.inteiroDaConsulta(requisicao, erros, "recurso_id", 1, MAIOR_ID);
		Long compromissoId = Pydantic.inteiroDaConsulta(requisicao, erros, "compromisso_id", 1, MAIOR_ID);
		erros.lancarSeHouver();
		Agenda agenda = consultas.agenda();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		var de = Objects.requireNonNull(data).atStartOfDay(fuso).toInstant();
		var ate = data.plusDays(1).atStartOfDay(fuso).toInstant();
		// Um dia só: sem o limite de 2 por dia da oferta ao contato (DAG3.6); as sugestões seguem as regras de oferta
		// recurso_id é quem a equipe escolheu: o motor só oferece com ele; compromisso_id (mover) não conta o próprio compromisso
		var opcoes = motor.horariosLivres(
				new ConsultaDeHorarios(agenda.idGravado(), Objects.requireNonNull(servicoId), de, ate, recursoId, null, SUGESTOES, recursoId, compromissoId));
		return opcoes.stream().map(o -> CalendarioJson.horario(o, fuso)).toList();
	}

	@GetMapping(BASE + "/hoje")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	CalendarioOut.HojeOut hoje() {
		portao.exigir();
		configuracao.garantirPadrao();
		var agenda = consultas.agenda();
		return CalendarioJson.hoje(consultas.hoje(), agenda.modoIa(), ZoneId.of(agenda.fuso()));
	}
}
