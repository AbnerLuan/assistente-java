package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.ConsultaDeHorarios;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.MotorDeHorarios;
import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeEspera;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import tools.jackson.databind.JsonNode;

/**
 * As ferramentas da agenda que a IA recebe (AG4, DG4.3): consultar horários livres, marcar, remarcar, cancelar e confirmar presença. Cada uma reconfere o portão do número na execução
 * (garantia 5), só enxerga compromissos da conversa do pedido (isolamento por conversa) e devolve ao modelo um código de erro, nunca o texto do erro interno. As escritas correm sob o
 * lock da conversa, só pelo tempo da operação da agenda (DG4.5). No modo sombra nada grava (DG4.15).
 */
@Component
@NoPerfilAtendimento
public class FerramentasDaAgenda {

	private static final Logger log = LoggerFactory.getLogger(FerramentasDaAgenda.class);

	static final String HORARIOS = "agenda_horarios";
	static final String MARCAR = "agenda_marcar";
	static final String REMARCAR = "agenda_remarcar";
	static final String CANCELAR = "agenda_cancelar";
	static final String CONFIRMAR = "agenda_confirmar";
	static final String LISTA_DE_ESPERA = "agenda_lista_de_espera";
	/** A ordem é fixa: muda o prefixo do cache só com a agenda ligada (DG4.3); a da lista de espera só entra com a lista ligada (DG6.7). */
	static final List<String> NOMES = List.of(HORARIOS, MARCAR, REMARCAR, CANCELAR, CONFIRMAR, LISTA_DE_ESPERA);
	private static final List<String> DIAS = List.of("seg", "ter", "qua", "qui", "sex", "sab", "dom");
	private static final Duration BUSCA = Duration.ofDays(90);
	private static final Set<String> CODIGOS_DE_DOMINIO = Set.of("horario_ocupado", "fora_da_oferta", "no_passado", "limite_de_futuros",
			"servico_nao_marcavel_pela_ia",
			"recurso_invalido", "nao_encontrado", "transicao_invalida", "ja_na_lista", "lista_de_espera_desligada");

	/** O que a ferramenta devolve ao modelo: o JSON e se é erro de uso ({@code is_error}: só {@code ferramenta_indisponivel} e {@code argumentos_invalidos}). */
	record Resultado(Map<String, Object> conteudo, boolean erroDeUso) {

		static Resultado ok(Map<String, Object> conteudo) {
			return new Resultado(conteudo, false);
		}

		static Resultado erro(String codigo) {
			return new Resultado(new LinkedHashMap<>(Map.of("erro", codigo)),
					"ferramenta_indisponivel".equals(codigo) || "argumentos_invalidos".equals(codigo));
		}
	}

	/** Entrada fora do esquema (tipo errado, campo a mais, valor fora da faixa). */
	private static final class ArgumentoInvalido extends RuntimeException {

		ArgumentoInvalido() {
			super(null, null, false, false);
		}
	}

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final OperacoesDaAgenda operacoes;
	private final MotorDeHorarios motor;
	private final EnviosDaAgenda envios;
	private final LocksDeConversa locks;
	private final Clock relogio;
	private final RegistroDoLaco registro;
	private final ListaDeEspera espera;
	private final EfeitosDaAgenda efeitos;

	FerramentasDaAgenda(PortaoDaAgenda portao, ConsultasDaAgenda consultas, OperacoesDaAgenda operacoes, MotorDeHorarios motor, EnviosDaAgenda envios,
			LocksDeConversa locks,
			Clock relogio, RegistroDoLaco registro, ListaDeEspera espera, EfeitosDaAgenda efeitos) {
		this.espera = espera;
		this.efeitos = efeitos;
		this.portao = portao;
		this.consultas = consultas;
		this.operacoes = operacoes;
		this.motor = motor;
		this.envios = envios;
		this.locks = locks;
		this.relogio = relogio;
		this.registro = registro;
	}

	// --- as definições (o que vai em "tools") ---

	private static Map<String, Object> campo(String tipo, String descricao) {
		var c = new LinkedHashMap<String, Object>();
		c.put("type", tipo);
		c.put("description", descricao);
		return c;
	}

	private static Map<String, Object> definicao(String nome, String descricao, Map<String, Object> propriedades, List<String> obrigatorios) {
		var esquema = new LinkedHashMap<String, Object>();
		esquema.put("type", "object");
		esquema.put("properties", propriedades);
		esquema.put("required", obrigatorios);
		esquema.put("additionalProperties", false);
		var f = new LinkedHashMap<String, Object>();
		f.put("name", nome);
		f.put("description", descricao);
		f.put("input_schema", esquema);
		return java.util.Collections.unmodifiableMap(f);
	}

	/** As cinco ferramentas da AG4 mais, com a lista de espera ligada na agenda, a da AG6 (DG6.7). */
	static List<Map<String, Object>> definicoes(boolean comListaDeEspera) {
		var todas = new ArrayList<>(definicoes());
		if (comListaDeEspera) {
			todas.add(definicaoDaLista());
		}
		return java.util.Collections.unmodifiableList(todas);
	}

	private static Map<String, Object> definicaoDaLista() {
		var dias = campo("array", "Opcional: os dias da semana que servem, entre seg, ter, qua, qui, sex, sab e dom (vazio: qualquer dia).");
		dias.put("items", Map.of("type", "string", "enum", DIAS));
		var periodos = campo("array", "Opcional: os períodos que servem, entre manha, tarde e noite (vazio: qualquer período).");
		periodos.put("items", Map.of("type", "string", "enum", List.of("manha", "tarde", "noite")));
		var props = new LinkedHashMap<String, Object>();
		props.put("servico_id", campo("integer", "Id do serviço."));
		props.put("recurso_id", campo("integer", "Opcional: id do profissional preferido."));
		props.put("dias", dias);
		props.put("periodos", periodos);
		props.put("sair", campo("boolean", "true para tirar a pessoa da lista de espera deste serviço."));
		return definicao(LISTA_DE_ESPERA,
				"Põe a pessoa desta conversa na lista de espera de um serviço (ou a tira, com sair), para ser avisada se um horário abrir. Use só depois que ela aceitar; nunca prometa que vai abrir.",
				props, List.of("servico_id"));
	}

	/** As cinco ferramentas, na ordem fixa. */
	static List<Map<String, Object>> definicoes() {
		var periodo = campo("string", "Opcional: manha, tarde ou noite.");
		periodo.put("enum", List.of("manha", "tarde", "noite"));
		var horarios = new LinkedHashMap<String, Object>();
		horarios.put("servico_id", campo("integer", "Id do serviço (o que o bloco agenda lista)."));
		horarios.put("recurso_id", campo("integer", "Opcional: id do profissional preferido."));
		horarios.put("a_partir_de", campo("string", "Opcional: data AAAA-MM-DD em que a busca começa (padrão: agora)."));
		horarios.put("periodo", periodo);
		var marcar = new LinkedHashMap<String, Object>();
		marcar.put("servico_id", campo("integer", "Id do serviço."));
		marcar.put("inicio", campo("string", "Início ISO 8601 com fuso, exatamente como agenda_horarios devolveu."));
		marcar.put("recurso_id", campo("integer", "Opcional: id do profissional, como agenda_horarios devolveu."));
		var nome = campo("string", "Nome da pessoa (1 a 120 caracteres).");
		nome.put("minLength", 1);
		nome.put("maxLength", 120);
		marcar.put("nome", nome);
		var remarcar = new LinkedHashMap<String, Object>();
		remarcar.put("compromisso_id", campo("integer", "Id de um compromisso desta conversa."));
		remarcar.put("novo_inicio", campo("string", "Novo início ISO 8601 com fuso."));
		remarcar.put("recurso_id", campo("integer", "Opcional: id do profissional."));
		var idDoCompromisso = new LinkedHashMap<String, Object>();
		idDoCompromisso.put("compromisso_id", campo("integer", "Id de um compromisso desta conversa."));
		return List.of(
				definicao(HORARIOS,
						"Consulta os horários livres de um serviço. Devolve no máximo as opções que a empresa oferece; ofereça só o que ela devolver.",
						horarios,
						List.of("servico_id")),
				definicao(MARCAR, "Marca um horário para a pessoa desta conversa. Só diga que marcou depois de ok.", marcar,
						List.of("servico_id", "inicio", "nome")),
				definicao(REMARCAR, "Remarca um compromisso desta conversa para outro horário.", remarcar, List.of("compromisso_id", "novo_inicio")),
				definicao(CANCELAR, "Cancela um compromisso desta conversa.", idDoCompromisso, List.of("compromisso_id")),
				definicao(CONFIRMAR, "Registra que a pessoa confirmou presença num compromisso desta conversa.", idDoCompromisso, List.of("compromisso_id")));
	}

	// --- a execução ---

	/** Executa a ferramenta. Nunca lança: o que não é de domínio vira {@code ferramenta_indisponivel} (só a classe da exceção vai ao log). */
	Resultado executar(SessaoDaAgenda s, String nome, JsonNode entrada) {
		try {
			if (portao.valeParaNumero(s.numeroId()).isEmpty()) {
				return Resultado.erro("ferramenta_indisponivel");
			}
			return switch (nome) {
				case HORARIOS -> horarios(s, entrada);
				case MARCAR -> marcar(s, entrada);
				case REMARCAR -> remarcar(s, entrada);
				case CANCELAR -> cancelar(s, entrada);
				case CONFIRMAR -> confirmar(s, entrada);
				case LISTA_DE_ESPERA -> listaDeEspera(s, entrada);
				default -> Resultado.erro("ferramenta_indisponivel");
			};
		}
		catch (ArgumentoInvalido | ErrosDeValidacao invalido) {
			return Resultado.erro("argumentos_invalidos");
		}
		catch (ErroDaAgenda erro) {
			return deDominio(erro, s, null);
		}
		catch (RuntimeException falha) {
			log.error("Agenda na IA: falha na ferramenta {} (conversa {}, {})", nome, s.conversaId(), falha.getClass().getSimpleName());
			return Resultado.erro("ferramenta_indisponivel");
		}
	}

	private Resultado deDominio(ErroDaAgenda erro, SessaoDaAgenda s, @Nullable ConsultaDeHorarios paraAlternativas) {
		String codigo = erro.codigo();
		if (!CODIGOS_DE_DOMINIO.contains(codigo)) {
			return Resultado.erro("ferramenta_indisponivel");
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("erro", codigo);
		List<Opcao> alternativas = erro.alternativas();
		if (alternativas.isEmpty() && paraAlternativas != null && ("horario_ocupado".equals(codigo) || "fora_da_oferta".equals(codigo))) {
			alternativas = motor.horariosLivres(paraAlternativas);
		}
		if (!alternativas.isEmpty()) {
			saida.put("alternativas", opcoes(s, alternativas));
		}
		return Resultado.ok(saida);
	}

	private List<Map<String, Object>> opcoes(SessaoDaAgenda s, List<Opcao> lista) {
		ZoneId fuso = ZoneId.of(s.agenda().fuso());
		var saida = new ArrayList<Map<String, Object>>();
		for (Opcao o : lista) {
			var m = new LinkedHashMap<String, Object>();
			m.put("inicio", o.inicio().atZone(fuso).toOffsetDateTime().toString());
			o.recursos().stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).findFirst().ifPresent(r -> m.put("recurso_id", r.id()));
			m.put("texto", o.texto());
			saida.add(m);
		}
		return saida;
	}

	private ConsultaDeHorarios consulta(SessaoDaAgenda s, long servicoId, Instant de, @Nullable Long recurso, @Nullable Periodo periodo) {
		return new ConsultaDeHorarios(s.agenda().agendaId(), servicoId, de, de.plus(BUSCA), recurso, periodo, s.agenda().ofertas());
	}

	// --- entradas ---

	private static void soCampos(JsonNode entrada, Set<String> permitidos) {
		if (entrada == null || !entrada.isObject()) {
			throw new ArgumentoInvalido();
		}
		for (String nome : entrada.propertyNames()) {
			if (!permitidos.contains(nome)) {
				throw new ArgumentoInvalido();
			}
		}
	}

	private static long inteiro(JsonNode entrada, String campo) {
		JsonNode v = entrada.get(campo);
		if (v == null || !v.isIntegralNumber() || !v.canConvertToLong() || v.asLong() < 1) {
			throw new ArgumentoInvalido();
		}
		return v.asLong();
	}

	private static @Nullable Long inteiroOpcional(JsonNode entrada, String campo) {
		JsonNode v = entrada.get(campo);
		return v == null || v.isNull() ? null : inteiro(entrada, campo);
	}

	private static String texto(JsonNode entrada, String campo) {
		JsonNode v = entrada.get(campo);
		if (v == null || !v.isString()) {
			throw new ArgumentoInvalido();
		}
		return v.asString();
	}

	private static Instant instante(JsonNode entrada, String campo) {
		String valor = texto(entrada, campo);
		try {
			return OffsetDateTime.parse(valor).toInstant();
		}
		catch (DateTimeParseException naoEOffset) {
			try {
				return ZonedDateTime.parse(valor).toInstant();
			}
			catch (DateTimeParseException invalido) {
				throw new ArgumentoInvalido();
			}
		}
	}

	private static @Nullable Map<Tipo, Long> recurso(@Nullable Long id) {
		return id == null ? null : Map.of(Tipo.PROFISSIONAL, id);
	}

	// --- agenda_horarios ---

	private Resultado horarios(SessaoDaAgenda s, JsonNode entrada) {
		soCampos(entrada, Set.of("servico_id", "recurso_id", "a_partir_de", "periodo"));
		long servicoId = inteiro(entrada, "servico_id");
		Long recurso = inteiroOpcional(entrada, "recurso_id");
		Periodo periodo = null;
		if (entrada.get("periodo") != null && !entrada.get("periodo").isNull()) {
			periodo = switch (texto(entrada, "periodo")) {
				case "manha" -> Periodo.MANHA;
				case "tarde" -> Periodo.TARDE;
				case "noite" -> Periodo.NOITE;
				default -> throw new ArgumentoInvalido();
			};
		}
		Instant agora = relogio.instant();
		Instant de = agora;
		if (entrada.get("a_partir_de") != null && !entrada.get("a_partir_de").isNull()) {
			try {
				LocalDate data = LocalDate.parse(texto(entrada, "a_partir_de"));
				Instant comeco = data.atStartOfDay(ZoneId.of(s.agenda().fuso())).toInstant();
				de = comeco.isAfter(agora) ? comeco : agora;
			}
			catch (DateTimeParseException invalida) {
				throw new ArgumentoInvalido();
			}
		}
		var servicos = consultas.servicosParaIa();
		var servico = servicos.stream().filter(sv -> sv.id() == servicoId).findFirst().orElse(null);
		if (servico == null) {
			return Resultado.erro("nao_encontrado");
		}
		if (!servico.iaPodeMarcar()) {
			return Resultado.erro("servico_nao_marcavel_pela_ia");
		}
		// O profissional preferido tem de existir, estar ativo e atender o serviço (como o agenda_marcar confere): nunca horário de quem não é dele
		if (recurso != null && !servico.profissionalIds().contains(recurso)) {
			return Resultado.erro("recurso_invalido");
		}
		List<Opcao> livres = motor.horariosLivres(consulta(s, servicoId, de, recurso, periodo));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("opcoes", opcoes(s, livres));
		return Resultado.ok(saida);
	}

	// --- agenda_marcar ---

	private Resultado marcar(SessaoDaAgenda s, JsonNode entrada) {
		soCampos(entrada, Set.of("servico_id", "inicio", "recurso_id", "nome"));
		long servicoId = inteiro(entrada, "servico_id");
		Instant inicio = instante(entrada, "inicio");
		Long recurso = inteiroOpcional(entrada, "recurso_id");
		String nome = texto(entrada, "nome").strip();
		if (nome.isEmpty() || nome.codePointCount(0, nome.length()) > 120) {
			throw new ArgumentoInvalido();
		}
		var anterior = s.marcacao();
		if (anterior != null && (anterior.servicoId() != servicoId || !anterior.inicio().equals(inicio))) {
			return Resultado.erro("uma_marcacao_por_vez");
		}
		if (anterior != null && !s.sombra()) {
			// o mesmo "sim" repetido na volta, depois de aceitar a oferta: devolve o compromisso que já é desta conversa (idempotente, como a AG4), sem tentar ocupar o horário de novo
			var jaMarcado = consultas.compromisso(anterior.compromissoId()).compromisso();
			if (ListaDeEspera.ehOferta(jaMarcado) && jaMarcado.conversaId() != null && jaMarcado.conversaId() == s.conversaId() && jaMarcado.situacao() != Situacao.CANCELADO) {
				return saidaDaMarcacao(jaMarcado);
			}
		}
		// A oferta já enviada vale mesmo com a lista desligada depois (o "sim" dentro do prazo a aceita); com a lista desligada nenhuma oferta nova sai
		var daEspera = espera.ofertaAberta(s.conversaId(), servicoId, inicio);
		if (daEspera.isPresent()) {
			return aceitarOferta(s, daEspera.get());
		}
		var pedido = new PedidoDeMarcacao(s.agenda().agendaId(), servicoId, null, inicio, null, recurso(recurso),
				new PedidoDeMarcacao.Contato(s.conversaId(), nome, Jids.telefoneDoJid(s.jid())), Origem.IA, false, s.sugere(), "", s.chave(), Autor.ia());
		if (s.sombra()) {
			var previa = consultas.previa(pedido, null);
			String profissional = previa.recursos().stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).map(RecursoEscolhido::nome).findFirst().orElse(null);
			s.registrarEfeito("marcar", 0, null, true);
			return Resultado.ok(simulado(consultas.textoDoHorario(inicio, profissional)));
		}
		Compromisso c;
		try {
			c = locks.comLock(s.numeroId(), s.jid(), () -> operacoes.marcar(pedido));
		}
		catch (ErroDaAgenda erro) {
			return deDominio(erro, s, consulta(s, servicoId, inicio.isAfter(relogio.instant()) ? inicio : relogio.instant(), recurso, null));
		}
		s.marcou(new SessaoDaAgenda.Marcacao(c.id(), servicoId, inicio));
		registrarEfeito(s, "marcar", c);
		return saidaDaMarcacao(c);
	}

	private Resultado saidaDaMarcacao(Compromisso c) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("compromisso_id", c.id());
		saida.put("texto", consultas.textoDoCompromisso(c));
		if (c.situacao() == Situacao.PENDENTE) {
			saida.put("aguardando_equipe", true);
		}
		return Resultado.ok(saida);
	}

	/** O "sim" ao horário que a lista de espera ofereceu (DG6.5): o pendente da oferta é aprovado (ou fica à espera da equipe, em sugere); não nasce outro compromisso. */
	private Resultado aceitarOferta(SessaoDaAgenda s, br.com.confirmia.assistente.agenda.Oferta oferta) {
		if (s.sombra()) {
			s.registrarEfeito("marcar", oferta.compromissoId(), null, true);
			return Resultado.ok(simulado(consultas.textoDoHorario(oferta.inicio(), null)));
		}
		Compromisso c;
		try {
			c = locks.comLock(s.numeroId(), s.jid(), () -> espera.aceitar(oferta, s.sugere(), Autor.ia()));
		}
		catch (ErroDaAgenda erro) {
			// a oferta venceu entre a leitura e o aceite (o horário pode já ser de outro): o modelo recebe as alternativas, nunca um "marcado"
			return deDominio(erro, s, consulta(s, oferta.servicoId(), oferta.inicio().isAfter(relogio.instant()) ? oferta.inicio() : relogio.instant(), null, null));
		}
		s.marcou(new SessaoDaAgenda.Marcacao(c.id(), oferta.servicoId(), oferta.inicio()));
		registrarEfeito(s, "marcar", c);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("compromisso_id", c.id());
		saida.put("texto", consultas.textoDoCompromisso(c));
		if (c.situacao() == Situacao.PENDENTE) {
			saida.put("aguardando_equipe", true);
			efeitos.avisarOfertaAceita(c.id());
		}
		return Resultado.ok(saida);
	}

	private static Map<String, Object> simulado(String texto) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("simulado", true);
		saida.put("texto", texto);
		return saida;
	}

	/** O compromisso, só se é desta conversa (de outra, ou inexistente: {@code nao_encontrado}, sem distinguir). */
	private Compromisso daConversa(SessaoDaAgenda s, long id) {
		Compromisso c = consultas.compromisso(id).compromisso();
		if (c.conversaId() == null || c.conversaId() != s.conversaId()) {
			throw new ErroDaAgenda("nao_encontrado");
		}
		return c;
	}

	/** O que remarcar e cancelar conferem antes de gravar: o prazo da IA e o modo sugere. {@code null} se pode seguir. */
	private @Nullable Resultado semPermissao(SessaoDaAgenda s, Compromisso c) {
		Instant limite = relogio.instant().plus(Duration.ofHours(s.agenda().iaAlteraAteHoras()));
		if (c.inicio().isBefore(limite)) {
			return Resultado.erro("fora_do_prazo");
		}
		if (s.sugere() && (c.situacao() == Situacao.MARCADO || c.situacao() == Situacao.CONFIRMADO)) {
			return Resultado.erro("so_a_equipe");
		}
		return null;
	}

	// --- agenda_remarcar ---

	private Resultado remarcar(SessaoDaAgenda s, JsonNode entrada) {
		soCampos(entrada, Set.of("compromisso_id", "novo_inicio", "recurso_id"));
		long id = inteiro(entrada, "compromisso_id");
		Instant novo = instante(entrada, "novo_inicio");
		Long recurso = inteiroOpcional(entrada, "recurso_id");
		Compromisso c = daConversa(s, id);
		Resultado negado = semPermissao(s, c);
		if (negado != null) {
			return negado;
		}
		if (c.situacao() == Situacao.CANCELADO || c.situacao() == Situacao.ATENDIDO || c.situacao() == Situacao.FALTOU) {
			return Resultado.erro("transicao_invalida");
		}
		if (c.inicio().equals(novo)) {
			return Resultado.ok(com(c, "ok", true));
		}
		if (s.sombra()) {
			s.registrarEfeito("remarcar", c.id(), null, true);
			return Resultado.ok(simulado(consultas.textoDoHorario(novo, null)));
		}
		Compromisso depois;
		try {
			depois = locks.comLock(s.numeroId(), s.jid(), () -> operacoes.remarcar(id, novo, recurso(recurso), Autor.ia()));
		}
		catch (ErroDaAgenda erro) {
			return deDominio(erro, s,
					c.servicoId() == null ? null : consulta(s, c.servicoId(), novo.isAfter(relogio.instant()) ? novo : relogio.instant(), recurso, null));
		}
		registrarEfeito(s, "remarcar", depois);
		return Resultado.ok(com(depois, "ok", true));
	}

	private Map<String, Object> com(Compromisso c, String chave, Object valor) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put(chave, valor);
		saida.put("compromisso_id", c.id());
		saida.put("texto", consultas.textoDoCompromisso(c));
		return saida;
	}

	// --- agenda_cancelar ---

	private Resultado cancelar(SessaoDaAgenda s, JsonNode entrada) {
		soCampos(entrada, Set.of("compromisso_id"));
		long id = inteiro(entrada, "compromisso_id");
		Compromisso c = daConversa(s, id);
		if (c.situacao() == Situacao.CANCELADO) {
			return Resultado.ok(com(c, "ok", true));
		}
		// "Não quero" a uma oferta da lista de espera é sempre possível: o pendente é do sistema e o prazo de alteração da IA é de quem já tem horário marcado
		Resultado negado = ListaDeEspera.ehOferta(c) && c.situacao() == Situacao.PENDENTE ? null : semPermissao(s, c);
		if (negado != null) {
			return negado;
		}
		if (s.sombra()) {
			s.registrarEfeito("cancelar", c.id(), null, true);
			return Resultado.ok(simulado(consultas.textoDoCompromisso(c)));
		}
		Compromisso depois;
		try {
			depois = locks.comLock(s.numeroId(), s.jid(), () -> operacoes.cancelar(id, Autor.ia()));
		}
		catch (ErroDaAgenda erro) {
			return deDominio(erro, s, null);
		}
		registrarEfeito(s, "cancelar", depois);
		return Resultado.ok(com(depois, "ok", true));
	}

	// --- agenda_lista_de_espera ---

	private static <T> java.util.Set<T> lista(JsonNode entrada, String campo, java.util.function.Function<String, @Nullable T> traduz, Class<T> tipo) {
		JsonNode v = entrada.get(campo);
		if (v == null || v.isNull()) {
			return java.util.Set.of();
		}
		if (!v.isArray() || v.size() > 7) {
			throw new ArgumentoInvalido();
		}
		var saida = new java.util.LinkedHashSet<T>();
		for (JsonNode item : v) {
			if (!item.isString()) {
				throw new ArgumentoInvalido();
			}
			T traduzido = traduz.apply(item.asString());
			if (traduzido == null) {
				throw new ArgumentoInvalido();
			}
			saida.add(traduzido);
		}
		return saida;
	}

	private static @Nullable DayOfWeek dia(String codigo) {
		int i = DIAS.indexOf(codigo);
		return i < 0 ? null : DayOfWeek.of(i + 1);
	}

	private static @Nullable Periodo periodoDe(String codigo) {
		return switch (codigo) {
			case "manha" -> Periodo.MANHA;
			case "tarde" -> Periodo.TARDE;
			case "noite" -> Periodo.NOITE;
			default -> null;
		};
	}

	private Resultado listaDeEspera(SessaoDaAgenda s, JsonNode entrada) {
		soCampos(entrada, Set.of("servico_id", "recurso_id", "dias", "periodos", "sair"));
		long servicoId = inteiro(entrada, "servico_id");
		Long recurso = inteiroOpcional(entrada, "recurso_id");
		java.util.Set<DayOfWeek> dias = lista(entrada, "dias", FerramentasDaAgenda::dia, DayOfWeek.class);
		java.util.Set<Periodo> periodos = lista(entrada, "periodos", FerramentasDaAgenda::periodoDe, Periodo.class);
		boolean sair = false;
		JsonNode campoSair = entrada.get("sair");
		if (campoSair != null && !campoSair.isNull()) {
			if (!campoSair.isBoolean()) {
				throw new ArgumentoInvalido();
			}
			sair = campoSair.asBoolean();
		}
		// reconferido na execução: a chave da lista pode ter sido desligada depois que a sessão abriu
		if (!consultas.agenda().listaDeEspera()) {
			return Resultado.erro("ferramenta_indisponivel");
		}
		var servico = consultas.servicosParaIa().stream().filter(sv -> sv.id() == servicoId).findFirst().orElse(null);
		if (servico == null) {
			return Resultado.erro("nao_encontrado");
		}
		if (!sair && !servico.iaPodeMarcar()) {
			return Resultado.erro("servico_nao_marcavel_pela_ia");
		}
		if (s.sombra()) {
			s.registrarEfeito(sair ? "sair_da_lista" : "lista_de_espera", 0, null, true);
			return Resultado.ok(simulado(sair ? TextosDaEspera.saiu(servico.nome()) : TextosDaEspera.entrou(servico.nome(), "")));
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		if (sair) {
			var entradaAtual = espera.daConversa(s.conversaId(), servicoId);
			if (entradaAtual.isEmpty()) {
				return Resultado.erro("nao_encontrado");
			}
			try {
				locks.comLock(s.numeroId(), s.jid(), () -> {
					espera.sair(entradaAtual.get().id(), Autor.ia());
					return null;
				});
			}
			catch (ErroDaAgenda erro) {
				return deDominio(erro, s, null);
			}
			saida.put("texto", TextosDaEspera.saiu(servico.nome()));
			return Resultado.ok(saida);
		}
		var pedido = new PedidoDeEspera(s.agenda().agendaId(), servicoId, recurso, s.conversaId(), dias.isEmpty() ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(dias),
				periodos.isEmpty() ? EnumSet.noneOf(Periodo.class) : EnumSet.copyOf(periodos), Origem.IA);
		br.com.confirmia.assistente.agenda.Entrada nova;
		try {
			nova = locks.comLock(s.numeroId(), s.jid(), () -> espera.entrar(pedido));
		}
		catch (ErroDaAgenda erro) {
			return deDominio(erro, s, null);
		}
		saida.put("texto", TextosDaEspera.entrou(servico.nome(), nova.preferencia()));
		return Resultado.ok(saida);
	}

	// --- agenda_confirmar ---

	private Resultado confirmar(SessaoDaAgenda s, JsonNode entrada) {
		soCampos(entrada, Set.of("compromisso_id"));
		long id = inteiro(entrada, "compromisso_id");
		Compromisso c = daConversa(s, id);
		if (c.situacao() == Situacao.CONFIRMADO) {
			return Resultado.ok(com(c, "ok", true));
		}
		if (s.sombra()) {
			s.registrarEfeito("confirmar", c.id(), null, true);
			return Resultado.ok(simulado(consultas.textoDoCompromisso(c)));
		}
		Compromisso depois;
		try {
			depois = locks.comLock(s.numeroId(), s.jid(), () -> operacoes.confirmar(id, Autor.ia()));
		}
		catch (ErroDaAgenda erro) {
			return deDominio(erro, s, null);
		}
		registrarEfeito(s, "confirmar", depois);
		return Resultado.ok(com(depois, "ok", true));
	}

	/** Anota o efeito (com o evento que a operação gravou) e o grava em {@code agenda_json} logo, numa transação própria: a recuperação lê dele (DG4.11). */
	private void registrarEfeito(SessaoDaAgenda s, String acao, Compromisso c) {
		Optional<Long> evento = envios.ultimoEventoDoCompromisso(c.id());
		s.registrarEfeito(acao, c.id(), evento.orElse(null), false);
		registro.gravar(s);
	}
}
