package br.com.confirmia.assistente.agenda.api;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ContatosParaAAgenda;
import br.com.confirmia.assistente.agenda.Entrada;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeEspera;
import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * A tela Agenda › Lista de espera (AG6, DG6.8): {@code GET /api/cliente/agenda/espera} (função {@code agenda}, ver) traz as entradas ativas e ofertadas e o indicador de horários recuperados
 * nos últimos 30 dias; {@code POST} inclui (a conversa, ou nome e telefone, que acha ou abre a conversa) e {@code DELETE /{id}} tira da lista (função {@code agenda}, editar). Com o portão
 * fechado, 404; com a lista desligada na agenda, 409 {@code lista_de_espera_desligada}.
 */
@RestController
@NoPerfilAtendimento
class ListaDeEsperaController {

	static final String ROTA = "/api/cliente/agenda/espera";
	private static final List<String> DIAS = List.of("seg", "ter", "qua", "qui", "sex", "sab", "dom");
	private static final Set<String> CAMPOS = Set.of("conversa_id", "nome", "telefone", "servico_id", "recurso_id", "dias", "periodos");
	/** A janela do indicador "recuperados pela lista de espera" na tela. */
	static final int DIAS_DO_INDICADOR = 30;

	@JsonPropertyOrder({"id", "conversa_id", "contato", "servico_id", "servico", "recurso_id", "recurso", "preferencia", "dias", "periodos", "situacao",
			"ofertado_inicio", "ofertado_ate",
			"valido_ate", "origem", "criado_em"})
	record EntradaOut(long id, @JsonProperty("conversa_id") long conversaId, String contato, @JsonProperty("servico_id") long servicoId, String servico,
			@JsonProperty("recurso_id") @Nullable Long recursoId, @Nullable String recurso, String preferencia, List<String> dias, List<String> periodos,
			String situacao,
			@JsonProperty("ofertado_inicio") @Nullable String ofertadoInicio, @JsonProperty("ofertado_ate") @Nullable String ofertadoAte,
			@JsonProperty("valido_ate") String validoAte, String origem, @JsonProperty("criado_em") String criadoEm) {
	}

	@JsonPropertyOrder({"ligada", "recuperados", "dias_do_indicador", "entradas"})
	record EsperaOut(boolean ligada, int recuperados, @JsonProperty("dias_do_indicador") int diasDoIndicador, List<EntradaOut> entradas) {
	}

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final ListaDeEspera espera;
	private final ContatosParaAAgenda contatos;
	private final Clock relogio;

	ListaDeEsperaController(PortaoDaAgenda portao, ConsultasDaAgenda consultas, ListaDeEspera espera, ContatosParaAAgenda contatos, Clock relogio) {
		this.portao = portao;
		this.consultas = consultas;
		this.espera = espera;
		this.contatos = contatos;
		this.relogio = relogio;
	}

	private static String instante(@Nullable Instant quando, ZoneId fuso) {
		return quando == null ? "" : CalendarioJson.instante(quando, fuso);
	}

	private static @Nullable String instanteOuNulo(@Nullable Instant quando, ZoneId fuso) {
		return quando == null ? null : CalendarioJson.instante(quando, fuso);
	}

	private static EntradaOut saida(Entrada e, ZoneId fuso) {
		return new EntradaOut(e.id(), e.conversaId(), e.contatoNome(), e.servicoId(), e.servicoNome(), e.recursoId(), e.recursoNome(), e.preferencia(),
				e.dias().stream().sorted().map(d -> DIAS.get(d.getValue() - 1)).toList(),
				e.periodos().stream().sorted().map(p -> p.name().toLowerCase(java.util.Locale.ROOT)).toList(),
				e.situacao().valor(), instanteOuNulo(e.ofertadoInicio(), fuso), instanteOuNulo(e.ofertadoAte(), fuso), e.validoAte().toString(),
				e.origem().valor(),
				instante(e.criadoEm(), fuso));
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	EsperaOut listar() {
		portao.exigir();
		Agenda agenda = consultas.agenda();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		LocalDate hoje = relogio.instant().atZone(fuso).toLocalDate();
		int recuperados = consultas.recuperadosPelaEspera(hoje.minusDays(DIAS_DO_INDICADOR - 1L), hoje);
		var entradas = agenda.listaDeEspera() ? espera.ativas(agenda.idGravado()).stream().map(e -> saida(e, fuso)).toList() : List.<EntradaOut>of();
		return new EsperaOut(agenda.listaDeEspera(), recuperados, DIAS_DO_INDICADOR, entradas);
	}

	private record Corpo(@Nullable Long conversaId, @Nullable String nome, @Nullable String telefone, long servicoId, @Nullable Long recursoId,
			Set<DayOfWeek> dias, Set<Periodo> periodos) {
	}

	private static @Nullable Corpo ler(HttpServletRequest requisicao, Erros erros) {
		JsonNode bruto = Pydantic.corpoJson(requisicao, erros);
		JsonNode obj = bruto == null ? null : Pydantic.objeto(erros, Pydantic.loc("body"), bruto);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		JsonNode no;
		Long conversaId = null;
		if ((no = obj.get("conversa_id")) != null && !no.isNull()) {
			conversaId = Pydantic.inteiro(erros, Pydantic.loc("body", "conversa_id"), no, 1, Long.MAX_VALUE);
		}
		String nome = null;
		if ((no = obj.get("nome")) != null && !no.isNull()) {
			nome = Pydantic.texto(erros, Pydantic.loc("body", "nome"), no, true, 1, 120, null);
		}
		String telefone = null;
		if ((no = obj.get("telefone")) != null && !no.isNull()) {
			String bruta = Pydantic.texto(erros, Pydantic.loc("body", "telefone"), no, true, null, 40, null);
			telefone = bruta == null || bruta.isEmpty() ? null : CalendarioJson.telefoneEmDigitos(erros, bruta, Pydantic.loc("body", "telefone"));
		}
		Long servicoId = null;
		if ((no = obj.get("servico_id")) == null) {
			Pydantic.faltando(erros, Pydantic.loc("body", "servico_id"));
		}
		else {
			servicoId = Pydantic.inteiro(erros, Pydantic.loc("body", "servico_id"), no, 1, Long.MAX_VALUE);
		}
		Long recursoId = null;
		if ((no = obj.get("recurso_id")) != null && !no.isNull()) {
			recursoId = Pydantic.inteiro(erros, Pydantic.loc("body", "recurso_id"), no, 1, Long.MAX_VALUE);
		}
		var dias = new LinkedHashSet<DayOfWeek>();
		if ((no = obj.get("dias")) != null && !no.isNull()) {
			if (!no.isArray()) {
				erros.adicionar(Pydantic.loc("body", "dias"), "Input should be a valid list");
			}
			else {
				int i = 0;
				for (JsonNode item : no) {
					String codigo = Pydantic.literal(erros, Pydantic.loc("body", "dias", i++), item, DIAS);
					if (codigo != null) {
						dias.add(DayOfWeek.of(DIAS.indexOf(codigo) + 1));
					}
				}
			}
		}
		var periodos = new LinkedHashSet<Periodo>();
		if ((no = obj.get("periodos")) != null && !no.isNull()) {
			if (!no.isArray()) {
				erros.adicionar(Pydantic.loc("body", "periodos"), "Input should be a valid list");
			}
			else {
				int i = 0;
				for (JsonNode item : no) {
					String codigo = Pydantic.literal(erros, Pydantic.loc("body", "periodos", i++), item, List.of("manha", "tarde", "noite"));
					if (codigo != null) {
						periodos.add(Periodo.valueOf(codigo.toUpperCase(java.util.Locale.ROOT)));
					}
				}
			}
		}
		if (conversaId == null && (nome == null || telefone == null) && erros.tamanho() == antes) {
			erros.adicionar(Pydantic.loc("body", "conversa_id"), "informe a conversa, ou o nome e o telefone");
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS);
		if (erros.tamanho() > antes || servicoId == null) {
			return null;
		}
		return new Corpo(conversaId, nome, telefone, servicoId, recursoId, dias, periodos);
	}

	@PostMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Object> incluir(HttpServletRequest requisicao) {
		portao.exigir();
		Agenda agenda = consultas.agenda();
		var erros = new Erros();
		Corpo corpo = ler(requisicao, erros);
		erros.lancarSeHouver();
		Objects.requireNonNull(corpo);
		if (consultas.servicosParaIa().stream().noneMatch(s -> s.id() == corpo.servicoId())) {
			erros.adicionar(Pydantic.loc("body", "servico_id"), "serviço não encontrado nesta agenda");
			erros.lancarSeHouver();
		}
		Long conversaId = corpo.conversaId();
		if (conversaId != null) {
			if (contatos.daConversa(conversaId).isEmpty()) {
				erros.adicionar(Pydantic.loc("body", "conversa_id"), "conversa não encontrada neste atendimento");
				erros.lancarSeHouver();
			}
		}
		else {
			conversaId = contatos.conversaDoTelefone(agenda.idGravado(), Objects.requireNonNull(corpo.nome()), Objects.requireNonNull(corpo.telefone()))
					.orElse(null);
			if (conversaId == null) {
				erros.adicionar(Pydantic.loc("body", "telefone"), "telefone inválido, ou a agenda não tem número ativo para falar com essa pessoa");
				erros.lancarSeHouver();
			}
		}
		var pedido = new PedidoDeEspera(agenda.idGravado(), corpo.servicoId(), corpo.recursoId(), Objects.requireNonNull(conversaId),
				corpo.dias().isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(corpo.dias()),
				corpo.periodos().isEmpty() ? EnumSet.noneOf(Periodo.class) : EnumSet.copyOf(corpo.periodos()), Origem.PAINEL);
		Entrada entrada = espera.entrar(pedido);
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saida(entrada, ZoneId.of(agenda.fuso())));
	}

	@DeleteMapping(ROTA + "/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	ResponseEntity<Void> tirar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		portao.exigir();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var sessao = (Sessao) Objects.requireNonNull(requisicao.getAttribute(Sessao.ATRIBUTO));
		espera.sair(Objects.requireNonNull(id), new Autor(Origem.PAINEL, sessao.usuarioId()));
		return ResponseEntity.noContent().build();
	}
}
