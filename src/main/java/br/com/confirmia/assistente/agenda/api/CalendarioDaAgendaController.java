package br.com.confirmia.assistente.agenda.api;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.agenda.Agenda;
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
	Map<String, Object> obter(HttpServletRequest requisicao) {
		portao.exigir();
		// Como abrir a configuração (DAG2.5): garante a agenda padrão, idempotente; quem só vê o calendário também chega aqui antes de alguém configurar
		configuracao.garantirPadrao();
		VisaoDaConfiguracao visao = consultas.configuracao();
		Agenda agenda = visao.agenda();
		Map<String, String> funcoes = funcoes(permissoes, (Sessao) Objects.requireNonNull(requisicao.getAttribute(Sessao.ATRIBUTO)));
		var m = new LinkedHashMap<String, Object>();
		var dados = new LinkedHashMap<String, Object>();
		dados.put("fuso", agenda.fuso());
		dados.put("ativa", agenda.ativa());
		dados.put("passo_min", agenda.passoMin());
		dados.put("expediente", ConfiguracaoDaAgendaJson.expediente(agenda.expedienteJson()));
		m.put("agenda", dados);
		m.put("recursos", visao.recursos().stream().filter(r -> r.recurso().ativo()).map(r -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", r.recurso().id());
			item.put("tipo", r.recurso().tipo().valor());
			item.put("nome", r.recurso().nome());
			item.put("ordem", r.recurso().ordem());
			item.put("expediente", r.recurso().expedienteJson() == null ? null : ConfiguracaoDaAgendaJson.expediente(r.recurso().expedienteJson()));
			return item;
		}).toList());
		m.put("servicos", visao.servicos().stream().filter(s -> s.servico().ativo()).map(s -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", s.servico().id());
			item.put("nome", s.servico().nome());
			item.put("duracao_min", s.servico().duracaoMin());
			item.put("recurso_ids", s.servico().recursoIds());
			return item;
		}).toList());
		m.put("pode_configurar", "editar".equals(funcoes.get("cliente_config")));
		m.put("pode_avisar_contato", "editar".equals(funcoes.get(PortaoDaAgenda.FUNCAO)) && "editar".equals(funcoes.get("atendimento_envio")));
		m.put("pode_abrir_conversa", funcoes.containsKey("atendimento_conversas"));
		m.put("hoje", relogio.instant().atZone(ZoneId.of(agenda.fuso())).toLocalDate().toString());
		return m;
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
			return consultas.compromissosDaConversa(conversaId).stream().map(c -> CalendarioJson.compromisso(c, fuso, agora)).toList();
		}
		LocalDate[] periodo = periodo(requisicao, erros);
		Long recursoId = Pydantic.inteiroDaConsulta(requisicao, erros, "recurso_id", 1, MAIOR_ID);
		Boolean cancelados = Pydantic.booleanoDaConsulta(requisicao, erros, "cancelados");
		erros.lancarSeHouver();
		Agenda agenda = consultas.agenda();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		var agora = relogio.instant();
		return consultas.compromissos(periodo[0], periodo[1], recursoId, Boolean.TRUE.equals(cancelados)).stream()
				.map(c -> CalendarioJson.compromisso(c, fuso, agora)).toList();
	}

	@GetMapping(BASE + "/bloqueios")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	List<Map<String, Object>> bloqueios(HttpServletRequest requisicao) {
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
	List<Map<String, Object>> horarios(HttpServletRequest requisicao) {
		portao.exigir();
		var erros = new Erros();
		Long servicoId = Pydantic.inteiroDaConsulta(requisicao, erros, "servico_id", 1, MAIOR_ID);
		if (servicoId == null && erros.vazio()) {
			Pydantic.faltando(erros, Pydantic.loc("query", "servico_id"));
		}
		LocalDate data = dataDaConsulta(requisicao, erros, "data");
		Long recursoId = Pydantic.inteiroDaConsulta(requisicao, erros, "recurso_id", 1, MAIOR_ID);
		erros.lancarSeHouver();
		Agenda agenda = consultas.agenda();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		var de = Objects.requireNonNull(data).atStartOfDay(fuso).toInstant();
		var ate = data.plusDays(1).atStartOfDay(fuso).toInstant();
		// Um dia só: sem o limite de 2 por dia da oferta ao contato (DAG3.6); as sugestões seguem as regras de oferta
		var opcoes = motor.horariosLivres(
				new ConsultaDeHorarios(Objects.requireNonNull(agenda.id()), Objects.requireNonNull(servicoId), de, ate, recursoId, null, SUGESTOES));
		return opcoes.stream().map(o -> CalendarioJson.horario(o, fuso)).toList();
	}

	@GetMapping(BASE + "/hoje")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	Map<String, Object> hoje() {
		portao.exigir();
		configuracao.garantirPadrao();
		ZoneId fuso = ZoneId.of(consultas.agenda().fuso());
		return CalendarioJson.hoje(consultas.hoje(), fuso);
	}
}
