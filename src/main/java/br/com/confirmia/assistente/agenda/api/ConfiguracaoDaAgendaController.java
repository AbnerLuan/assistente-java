package br.com.confirmia.assistente.agenda.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.ConfiguracaoDaAgenda;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.RecursoComUso;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.ServicoComUso;
import br.com.confirmia.assistente.agenda.SugestaoDeServicos;
import br.com.confirmia.assistente.agenda.VisaoDaConfiguracao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Configurar a agenda no painel do cliente (spec AG2): as nove rotas {@code /api/cliente/agenda/...} sobre a agenda do cliente (DAG2.3), todas em {@code cliente_config}. Cada rota
 * chama o portão da agenda antes de ler qualquer tabela dela: chave geral ou função desligada é 404 "Not Found" (DAG2.4).
 */
@RestController
@NoPerfilAtendimento
class ConfiguracaoDaAgendaController {

	private static final String BASE = "/api/cliente/agenda";
	private static final String PARA_LIGAR = "Para ligar a agenda, cadastre pelo menos um serviço e um horário.";

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final ConfiguracaoDaAgenda configuracao;
	private final SugestaoDeServicos sugestao;

	ConfiguracaoDaAgendaController(PortaoDaAgenda portao, ConsultasDaAgenda consultas, ConfiguracaoDaAgenda configuracao, SugestaoDeServicos sugestao) {
		this.portao = portao;
		this.consultas = consultas;
		this.configuracao = configuracao;
		this.sugestao = sugestao;
	}

	@GetMapping(BASE + "/configuracao")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "ver")
	Map<String, Object> obter() {
		portao.exigir();
		// DAG2.5: abrir a configuração garante a agenda padrão (idempotente)
		configuracao.garantirPadrao();
		return ConfiguracaoDaAgendaJson.configuracao(consultas.configuracao());
	}

	@PutMapping(BASE + "/configuracao")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravar(HttpServletRequest requisicao) {
		portao.exigir();
		Agenda atual = consultas.configuracao().agenda();
		var erros = new Erros();
		Agenda nova = ConfiguracaoDaAgendaJson.lerAgenda(requisicao, atual, erros);
		erros.lancarSeHouver();
		configuracao.salvarAgenda(Objects.requireNonNull(nova));
		return ConfiguracaoDaAgendaJson.configuracao(consultas.configuracao());
	}

	@PostMapping(BASE + "/recursos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criarRecurso(HttpServletRequest requisicao) {
		portao.exigir();
		VisaoDaConfiguracao visao = consultas.configuracao();
		int proxima = visao.recursos().stream().mapToInt(r -> r.recurso().ordem() + 1).max().orElse(0);
		var erros = new Erros();
		Recurso novo = ConfiguracaoDaAgendaJson.lerRecurso(requisicao, Objects.requireNonNull(visao.agenda().id()), null, proxima, erros);
		erros.lancarSeHouver();
		Recurso salvo = configuracao.salvarRecurso(Objects.requireNonNull(novo));
		return criado(ConfiguracaoDaAgendaJson.recurso(salvo, 0));
	}

	@PutMapping(BASE + "/recursos/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravarRecurso(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		portao.exigir();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		VisaoDaConfiguracao visao = consultas.configuracao();
		RecursoComUso atual = id == null ? null : visao.recursos().stream().filter(r -> id.equals(r.recurso().id())).findFirst().orElse(null);
		if (id != null && atual == null) {
			// o id de outro cliente é invisível sob o RLS: o mesmo 404 do id que não existe
			throw new ErroDaAgenda("nao_encontrado");
		}
		Recurso novo = ConfiguracaoDaAgendaJson.lerRecurso(requisicao, Objects.requireNonNull(visao.agenda().id()), atual == null ? null : atual.recurso(), 0,
				erros);
		erros.lancarSeHouver();
		configuracao.salvarRecurso(Objects.requireNonNull(novo));
		return ConfiguracaoDaAgendaJson.recurso(Objects.requireNonNull(releituraDoRecurso(id)));
	}

	@PostMapping(BASE + "/servicos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criarServico(HttpServletRequest requisicao) {
		portao.exigir();
		VisaoDaConfiguracao visao = consultas.configuracao();
		var erros = new Erros();
		Servico novo = ConfiguracaoDaAgendaJson.lerServico(requisicao, Objects.requireNonNull(visao.agenda().id()), null, erros);
		erros.lancarSeHouver();
		Servico salvo = configuracao.salvarServico(Objects.requireNonNull(novo));
		return criado(ConfiguracaoDaAgendaJson.servico(salvo, 0));
	}

	@PutMapping(BASE + "/servicos/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravarServico(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		portao.exigir();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		VisaoDaConfiguracao visao = consultas.configuracao();
		ServicoComUso atual = id == null ? null : visao.servicos().stream().filter(s -> id.equals(s.servico().id())).findFirst().orElse(null);
		if (id != null && atual == null) {
			throw new ErroDaAgenda("nao_encontrado");
		}
		Servico novo = ConfiguracaoDaAgendaJson.lerServico(requisicao, Objects.requireNonNull(visao.agenda().id()), atual == null ? null : atual.servico(),
				erros);
		erros.lancarSeHouver();
		configuracao.salvarServico(Objects.requireNonNull(novo));
		return ConfiguracaoDaAgendaJson.servico(Objects.requireNonNull(releituraDoServico(id)));
	}

	@PostMapping(BASE + "/ligar")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	Map<String, Object> ligar() {
		portao.exigir();
		long agendaId = Objects.requireNonNull(consultas.configuracao().agenda().id());
		try {
			configuracao.ativar(agendaId);
		}
		catch (ErrosDeValidacao faltando) {
			throw new ErroHttp(422, PARA_LIGAR);
		}
		return situacao();
	}

	@PostMapping(BASE + "/desligar")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	Map<String, Object> desligar() {
		portao.exigir();
		configuracao.desativar(Objects.requireNonNull(consultas.configuracao().agenda().id()));
		return situacao();
	}

	@PostMapping(BASE + "/servicos/sugestao")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	Map<String, Object> sugerir() {
		portao.exigir();
		var existentes = consultas.configuracao().servicos().stream().map(s -> chave(s.servico().nome())).toList();
		var resultado = sugestao.sugerir();
		var m = new LinkedHashMap<String, Object>();
		// Os nomes que já são serviços da agenda não voltam (sem acento nem maiúscula)
		m.put("nomes", resultado.nomes().stream().filter(n -> !existentes.contains(chave(n))).toList());
		m.put("motivo", resultado.motivo());
		return m;
	}

	private static String chave(String nome) {
		return java.util.regex.Pattern.compile("\\p{M}+").matcher(java.text.Normalizer.normalize(nome, java.text.Normalizer.Form.NFD)).replaceAll("")
				.toLowerCase(java.util.Locale.ROOT).strip();
	}

	private Map<String, Object> situacao() {
		VisaoDaConfiguracao visao = consultas.configuracao();
		var m = new LinkedHashMap<String, Object>();
		m.put("ativa", visao.agenda().ativa());
		m.put("ligada_em", ConfiguracaoDaAgendaJson.instante(visao.ligadaEm(), visao.agenda().fuso()));
		return m;
	}

	private @org.jspecify.annotations.Nullable RecursoComUso releituraDoRecurso(@org.jspecify.annotations.Nullable Long id) {
		List<RecursoComUso> todos = consultas.configuracao().recursos();
		return todos.stream().filter(r -> Objects.equals(id, r.recurso().id())).findFirst().orElse(null);
	}

	private @org.jspecify.annotations.Nullable ServicoComUso releituraDoServico(@org.jspecify.annotations.Nullable Long id) {
		return consultas.configuracao().servicos().stream().filter(s -> Objects.equals(id, s.servico().id())).findFirst().orElse(null);
	}

	private static ResponseEntity<Map<String, Object>> criado(Map<String, Object> corpo) {
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(corpo);
	}
}
