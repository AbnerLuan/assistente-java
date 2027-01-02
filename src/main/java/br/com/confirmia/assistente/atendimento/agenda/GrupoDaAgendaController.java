package br.com.confirmia.assistente.atendimento.agenda;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.painel.GravacaoDaConfig;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.Falha502;
import br.com.confirmia.assistente.numeros.GruposDoNumero;
import br.com.confirmia.assistente.numeros.GruposIndisponiveis;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * A equipe pelo WhatsApp no painel do cliente (AG7, DG7.10 e DG7.11), na aba "IA e avisos": os grupos de que cada número participa e a escolha do grupo da equipe (o mesmo {@code grupo_interno_jid} da
 * transferência, com a mesma validação e gravação do painel da equipe), os avisos e a hora do resumo e os telefones do dono. Todas em {@code cliente_config}; o portão da agenda antes de ler qualquer tabela dela
 * (desligado ou número de outro cliente: 404 "Not Found").
 */
@RestController
@NoPerfilAtendimento
class GrupoDaAgendaController {

	private static final String BASE = "/api/cliente/agenda";

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final AvisosDaAgenda avisos;
	private final TelefonesDoDono telefones;
	private final GravacaoDaConfig gravacao;
	private final GruposDoNumero gruposDoNumero;
	private final ConfigDoAtendimento configs;
	private final FreiosDaAgenda freios;

	GrupoDaAgendaController(PortaoDaAgenda portao, ConsultasDaAgenda consultas, AvisosDaAgenda avisos, TelefonesDoDono telefones, GravacaoDaConfig gravacao,
			GruposDoNumero gruposDoNumero, ConfigDoAtendimento configs, FreiosDaAgenda freios) {
		this.configs = configs;
		this.freios = freios;
		this.portao = portao;
		this.consultas = consultas;
		this.avisos = avisos;
		this.telefones = telefones;
		this.gravacao = gravacao;
		this.gruposDoNumero = gruposDoNumero;
	}

	/** A validação do modelo da agenda vira o 422 de sempre ({@code loc ["body", campo]}); o advice da agenda só vale para {@code agenda.api}. */
	@org.springframework.web.bind.annotation.ExceptionHandler(ErrosDeValidacao.class)
	ResponseEntity<Map<String, List<Map<String, Object>>>> validacao(ErrosDeValidacao erro) {
		var itens = new java.util.ArrayList<Map<String, Object>>();
		erro.campos().forEach((campo, mensagem) -> itens.add(Map.of("loc", List.of("body", campo), "msg", mensagem)));
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON).body(Map.of("detail", itens));
	}

	/** A Evolution fora do ar ou o número desconectado ao listar os grupos: 502 como no painel dos números (nunca 500). */
	@org.springframework.web.bind.annotation.ExceptionHandler(GruposIndisponiveis.class)
	ResponseEntity<Falha502> falhaDaEvolution(GruposIndisponiveis erro) {
		return NumerosDoPerfil.resposta502(erro.codigo());
	}

	private static ErroHttp naoEncontrado() {
		return new ErroHttp(404, "Not Found");
	}

	private void exigirOPortao() {
		if (!portao.valeParaCliente()) {
			throw naoEncontrado();
		}
	}

	/** O número é de um número do cliente apontado para a agenda dele (o de outro cliente é invisível sob o RLS). */
	private long numeroDaAgenda(String idBruto) {
		exigirOPortao();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		long numeroId = java.util.Objects.requireNonNull(id);
		try {
			if (!consultas.numerosDaAgenda(consultas.agenda().idGravado()).contains(numeroId)) {
				throw naoEncontrado();
			}
		}
		catch (ErroDaAgenda semAgenda) {
			throw naoEncontrado();
		}
		return numeroId;
	}

	@GetMapping(BASE + "/numeros/{numero_id}/grupos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "ver")
	List<Map<String, Object>> grupos(@PathVariable("numero_id") String idBruto) {
		long numeroId = numeroDaAgenda(idBruto);
		return gruposDoNumero.listar(numeroId);
	}

	/** O grupo da equipe gravado hoje no número ({@code null} se não há), para a tela mostrar a escolha ao reabrir. */
	@GetMapping(BASE + "/numeros/{numero_id}/grupo")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "ver")
	Map<String, Object> grupoDoNumero(@PathVariable("numero_id") String idBruto) {
		long numeroId = numeroDaAgenda(idBruto);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("numero_id", numeroId);
		saida.put("grupo_jid", configs.config(numeroId).grupoInternoJid());
		return saida;
	}

	@PutMapping(BASE + "/numeros/{numero_id}/grupo")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> escolherGrupo(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		long numeroId = numeroDaAgenda(idBruto);
		var erros = new Erros();
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		erros.lancarSeHouver();
		Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, java.util.Set.of("grupo_jid"));
		JsonNode no = corpo.get("grupo_jid");
		if (no == null) {
			erros.adicionar(Pydantic.loc("body", "grupo_jid"), "Field required");
		}
		erros.lancarSeHouver();
		String grupo = null;
		if (!no.isNull()) {
			grupo = Pydantic.texto(erros, Pydantic.loc("body", "grupo_jid"), no, true, 1, 100, "^[0-9A-Za-z._-]+@g\\.us$");
			erros.lancarSeHouver();
		}
		var campos = new LinkedHashMap<String, Object>();
		campos.put("grupo_interno_jid", grupo);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("numero_id", numeroId);
		saida.put("grupo_jid", gravacao.gravar(numeroId, campos).get("grupo_interno_jid"));
		return saida;
	}

	// --- avisos, hora do resumo e telefones do dono ---

	private static Map<String, Object> telefoneSaida(AvisosDaAgenda.Telefone t) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", t.id());
		m.put("telefone", t.telefone());
		m.put("opera", t.opera());
		return m;
	}

	private Map<String, Object> visao() {
		AvisosDaAgenda.Visao v = avisos.ver();
		var saida = new LinkedHashMap<String, Object>();
		saida.put("avisos", v.avisos());
		saida.put("resumo_hora", v.resumoHora());
		saida.put("telefones", v.telefones().stream().map(GrupoDaAgendaController::telefoneSaida).toList());
		saida.put("grupo_sem_prefixo", v.grupoSemPrefixo());
		return saida;
	}

	@GetMapping(BASE + "/avisos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "ver")
	Map<String, Object> verAvisos() {
		exigirOPortao();
		return visao();
	}

	@PutMapping(BASE + "/avisos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravarAvisos(HttpServletRequest requisicao) {
		exigirOPortao();
		var erros = new Erros();
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		erros.lancarSeHouver();
		Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, java.util.Set.of("avisos", "resumo_hora", "grupo_sem_prefixo"));
		Map<String, Boolean> ligados = null;
		JsonNode no = corpo.get("avisos");
		if (no != null) {
			if (!no.isObject()) {
				erros.adicionar(Pydantic.loc("body", "avisos"), "Input should be a valid dictionary or object");
			}
			else {
				ligados = new LinkedHashMap<>();
				for (String chave : no.propertyNames()) {
					if (!no.get(chave).isBoolean()) {
						erros.adicionar(Pydantic.loc("body", "avisos", chave), "Input should be a valid boolean");
					}
					else {
						ligados.put(chave, no.get(chave).asBoolean());
					}
				}
			}
		}
		String hora = null;
		if (corpo.get("resumo_hora") != null) {
			hora = Pydantic.texto(erros, Pydantic.loc("body", "resumo_hora"), corpo.get("resumo_hora"), true, 1, 5, null);
		}
		Boolean semPrefixo = null;
		JsonNode marca = corpo.get("grupo_sem_prefixo");
		if (marca != null) {
			if (!marca.isBoolean()) {
				erros.adicionar(Pydantic.loc("body", "grupo_sem_prefixo"), "Input should be a valid boolean");
			}
			else {
				semPrefixo = marca.asBoolean();
			}
		}
		erros.lancarSeHouver();
		conferirJanelaDoResumo(hora);
		avisos.salvar(ligados, hora);
		if (semPrefixo != null) {
			avisos.definirGrupoSemPrefixo(semPrefixo);
		}
		return visao();
	}

	/**
	 * O resumo sai da hora configurada até 2 h depois, e só dentro da janela de envio da agenda (a mesma dos avisos do dia da AG5): uma hora cujo prazo acaba antes de a janela abrir, ou que cai depois de ela
	 * fechar, nunca enviaria. A hora do padrão (07:30) vale: o resumo sai quando a janela abre.
	 */
	private void conferirJanelaDoResumo(@org.jspecify.annotations.Nullable String hora) {
		// Formato inválido é recusado por quem grava, com a mensagem de formato
		if (hora == null || !hora.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) {
			return;
		}
		java.time.LocalTime h = java.time.LocalTime.parse(hora);
		java.time.LocalTime menor = freios.abre().minusHours(2);
		java.time.LocalTime fecha = freios.fecha();
		if (h.isBefore(menor) || !h.isBefore(fecha)) {
			var formato = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
			throw new ErrosDeValidacao(Map.of("resumo_hora", "Escolha uma hora entre " + menor.format(formato) + " e " + fecha.minusMinutes(1).format(formato)
					+ ": os avisos só saem das " + freios.abre().format(formato) + " às " + fecha.format(formato)));
		}
	}

	@PostMapping(BASE + "/avisos/telefones")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> adicionarTelefone(HttpServletRequest requisicao) {
		exigirOPortao();
		var erros = new Erros();
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		erros.lancarSeHouver();
		Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, java.util.Set.of("telefone"));
		if (corpo.get("telefone") == null) {
			erros.adicionar(Pydantic.loc("body", "telefone"), "Field required");
		}
		erros.lancarSeHouver();
		String bruto = Pydantic.texto(erros, Pydantic.loc("body", "telefone"), corpo.get("telefone"), true, 1, 40, null);
		erros.lancarSeHouver();
		try {
			var sessao = (br.com.confirmia.assistente.base.seguranca.Sessao) requisicao
					.getAttribute(br.com.confirmia.assistente.base.seguranca.Sessao.ATRIBUTO);
			var novo = telefones.adicionar(bruto, sessao == null || sessao.equipe() != null ? null : sessao.usuarioId());
			return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(telefoneSaida(novo));
		}
		catch (ContatosIgnorados.Invalido invalido) {
			throw new ErroHttp(422, invalido.mensagem());
		}
		catch (ContatosIgnorados.ListaCheia cheia) {
			throw new ErroHttp(422, ContatosIgnorados.ListaCheia.MENSAGEM);
		}
		catch (ErroDaAgenda erro) {
			throw switch (erro.codigo()) {
				case "limite_de_telefones" -> new ErroHttp(422, "São no máximo " + AvisosDaAgenda.MAXIMO_DE_TELEFONES + " telefones.");
				case "telefone_repetido" -> new ErroHttp(409, "Este telefone já está na lista.");
				default -> naoEncontrado();
			};
		}
		catch (ErrosDeValidacao outra) {
			throw new ErroHttp(422, "telefone inválido");
		}
	}

	/** Dá ou tira o poder de comandar a agenda pelo privado (spec AGD, DAGD.2). */
	@PutMapping(BASE + "/avisos/telefones/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> permitirComando(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		exigirOPortao();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		erros.lancarSeHouver();
		Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, java.util.Set.of("opera"));
		JsonNode no = corpo.get("opera");
		if (no == null) {
			erros.adicionar(Pydantic.loc("body", "opera"), "Field required");
		}
		else if (!no.isBoolean()) {
			erros.adicionar(Pydantic.loc("body", "opera"), "Input should be a valid boolean");
		}
		erros.lancarSeHouver();
		long telefoneId = java.util.Objects.requireNonNull(id);
		if (!avisos.definirOpera(telefoneId, java.util.Objects.requireNonNull(no).asBoolean())) {
			throw naoEncontrado();
		}
		return avisos.telefones().stream().filter(t -> t.id() == telefoneId).findFirst().map(GrupoDaAgendaController::telefoneSaida)
				.orElseThrow(GrupoDaAgendaController::naoEncontrado);
	}

	@DeleteMapping(BASE + "/avisos/telefones/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	Map<String, Object> removerTelefone(@PathVariable("id") String idBruto) {
		exigirOPortao();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		if (!telefones.remover(java.util.Objects.requireNonNull(id))) {
			throw naoEncontrado();
		}
		return Map.of("ok", true);
	}
}
