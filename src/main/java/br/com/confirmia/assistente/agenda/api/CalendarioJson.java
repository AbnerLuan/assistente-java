package br.com.confirmia.assistente.agenda.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.Aviso;
import br.com.confirmia.assistente.agenda.Bloqueio;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.Conflito;
import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.Previa;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.ResumoDeHoje;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.MaquinaDeEstados;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * Os DTOs das rotas do calendário (spec AG3): a saída em {@code snake_case}, com os instantes no deslocamento do fuso da agenda mais {@code data_local} e {@code hora_local} prontos (DAG3.3), e a
 * leitura dos corpos, com as datas e horas locais da agenda convertidas aqui, na borda. O 422 sai no formato de hoje ({@code loc}, {@code msg}).
 */
final class CalendarioJson {

	private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
	private static final String PADRAO_DA_HORA = "^[0-9]{2}:[0-9]{2}$";
	private static final String PADRAO_DA_DATA = "^[0-9]{4}-[0-9]{2}-[0-9]{2}$";
	private static final String PADRAO_DA_DATA_E_HORA = "^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}$";
	private static final long GRANDE = Long.MAX_VALUE;
	static final int DIAS_MAXIMOS_DO_BLOQUEIO = 60;

	private static final Set<String> CAMPOS_DA_MARCACAO = Set.of("servico_id", "titulo", "duracao_min", "inicio", "recursos", "contato", "observacao",
			"encaixe");
	private static final Set<String> CAMPOS_DA_PREVIA = Set.of("servico_id", "titulo", "duracao_min", "inicio", "recursos", "contato", "observacao", "encaixe",
			"compromisso_id");
	private static final Set<String> CAMPOS_DO_CONTATO = Set.of("conversa_id", "nome", "telefone");
	private static final Set<String> CAMPOS_DO_MOVER = Set.of("inicio", "recursos", "encaixe");
	private static final Set<String> CAMPOS_DO_BLOQUEIO = Set.of("recurso_id", "dia_inteiro", "de", "ate", "inicio", "fim", "motivo");

	private CalendarioJson() {
	}

	// --- saída ---

	static String instante(Instant quando, ZoneId fuso) {
		return OffsetDateTime.ofInstant(quando, fuso).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
	}

	static String dataLocal(Instant quando, ZoneId fuso) {
		return quando.atZone(fuso).toLocalDate().toString();
	}

	static String horaLocal(Instant quando, ZoneId fuso) {
		return quando.atZone(fuso).toLocalTime().format(HORA);
	}

	private static @Nullable String ouNulo(@Nullable String texto) {
		return texto == null || texto.isBlank() ? null : texto;
	}

	static Map<String, Object> recurso(RecursoEscolhido r) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", r.id());
		m.put("tipo", r.tipo().valor());
		m.put("nome", r.nome());
		return m;
	}

	static Map<String, Object> compromisso(CompromissoVisto visto, ZoneId fuso, Instant agora) {
		Compromisso c = visto.compromisso();
		var m = new LinkedHashMap<String, Object>();
		m.put("id", c.id());
		m.put("inicio", instante(c.inicio(), fuso));
		m.put("fim", instante(c.fim(), fuso));
		m.put("data_local", dataLocal(c.inicio(), fuso));
		m.put("hora_local", horaLocal(c.inicio(), fuso));
		m.put("hora_fim_local", horaLocal(c.fim(), fuso));
		m.put("situacao", c.situacao().valor());
		m.put("origem", c.origem().valor());
		m.put("encaixe", c.encaixe());
		if (c.servicoId() == null) {
			m.put("servico", null);
		}
		else {
			var servico = new LinkedHashMap<String, Object>();
			servico.put("id", c.servicoId());
			servico.put("nome", visto.servicoNome() == null ? "" : visto.servicoNome());
			m.put("servico", servico);
		}
		m.put("titulo", ouNulo(c.titulo()));
		var contato = new LinkedHashMap<String, Object>();
		contato.put("nome", c.contatoNome());
		contato.put("telefone", c.contatoTelefone());
		contato.put("conversa_id", c.conversaId());
		m.put("contato", contato);
		m.put("recursos", c.recursos().stream().map(CalendarioJson::recurso).toList());
		m.put("observacao", ouNulo(c.observacao()));
		m.put("pendente_ate", c.pendenteAte() == null ? null : instante(c.pendenteAte(), fuso));
		m.put("acoes", MaquinaDeEstados.acoesDaTela(c.situacao(), !c.inicio().isAfter(agora)));
		return m;
	}

	static Map<String, Object> bloqueio(Bloqueio b, ZoneId fuso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", b.id());
		m.put("recurso_id", b.recursoId());
		m.put("inicio", instante(b.inicio(), fuso));
		m.put("fim", instante(b.fim(), fuso));
		m.put("motivo", ouNulo(b.motivo()));
		m.put("origem", b.origem());
		return m;
	}

	static Map<String, Object> horario(Opcao o, ZoneId fuso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("inicio", instante(o.inicio(), fuso));
		m.put("fim", instante(o.fim(), fuso));
		m.put("data_local", dataLocal(o.inicio(), fuso));
		m.put("hora_local", horaLocal(o.inicio(), fuso));
		m.put("recursos", o.recursos().stream().map(CalendarioJson::recurso).toList());
		m.put("texto", o.texto());
		return m;
	}

	static Map<String, Object> conflito(Conflito c, ZoneId fuso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("compromisso_id", c.compromissoId());
		m.put("inicio", instante(c.inicio(), fuso));
		m.put("fim", instante(c.fim(), fuso));
		m.put("hora_local", horaLocal(c.inicio(), fuso));
		m.put("contato_nome", c.contatoNome());
		m.put("servico_nome", c.servicoNome());
		m.put("recurso_nome", c.recursoNome());
		return m;
	}

	static Map<String, Object> previa(Previa p, ZoneId fuso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("fim", instante(p.fim(), fuso));
		m.put("recursos", p.recursos().stream().map(CalendarioJson::recurso).toList());
		m.put("conflitos", p.conflitos().stream().map(c -> conflito(c, fuso)).toList());
		m.put("avisos", p.avisos().stream().map(Aviso::valor).toList());
		return m;
	}

	static Map<String, Object> hoje(ResumoDeHoje h, ZoneId fuso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("data", h.data().toString());
		m.put("ativa", h.ativa());
		m.put("total", h.total());
		m.put("confirmados", h.confirmados());
		m.put("sem_confirmacao", h.semConfirmacao());
		var itens = new ArrayList<Map<String, Object>>();
		for (var p : h.pendentes()) {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", p.id());
			item.put("inicio", instante(p.inicio(), fuso));
			item.put("hora_local", horaLocal(p.inicio(), fuso));
			item.put("data_local", dataLocal(p.inicio(), fuso));
			item.put("contato_nome", p.contatoNome());
			item.put("servico_nome", p.servicoNome());
			itens.add(item);
		}
		var pendentes = new LinkedHashMap<String, Object>();
		pendentes.put("total", h.pendentesTotal());
		pendentes.put("itens", itens);
		m.put("pendentes", pendentes);
		m.put("marcados_pela_ia_7_dias", h.marcadosPelaIa7Dias());
		return m;
	}

	// --- entrada: datas e horas locais ---

	/** "AAAA-MM-DDTHH:MM" no fuso da agenda; hora inexistente ou ambígua no fuso é erro em {@code loc} (DAG3.3). */
	static @Nullable Instant dataEHora(Erros erros, List<Object> loc, @Nullable JsonNode no, ZoneId fuso) {
		if (no == null) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		String texto = Pydantic.texto(erros, loc, no, true, null, null, PADRAO_DA_DATA_E_HORA);
		if (texto == null) {
			return null;
		}
		LocalDateTime local;
		try {
			local = LocalDateTime.parse(texto);
		}
		catch (DateTimeParseException invalida) {
			erros.adicionar(loc, "informe a data e a hora (AAAA-MM-DDTHH:MM)");
			return null;
		}
		return localParaInstante(erros, loc, local, fuso);
	}

	private static @Nullable Instant localParaInstante(Erros erros, List<Object> loc, LocalDateTime local, ZoneId fuso) {
		if (fuso.getRules().getValidOffsets(local).size() != 1) {
			erros.adicionar(loc, "esse horário não existe ou é ambíguo no fuso da agenda");
			return null;
		}
		return ZonedDateTime.of(local, fuso).toInstant();
	}

	/** "AAAA-MM-DD"; {@code nulo} com o erro em {@code erros} se faltar ou não for uma data. */
	static @Nullable LocalDate data(Erros erros, List<Object> loc, @Nullable JsonNode no) {
		if (no == null) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		String texto = Pydantic.texto(erros, loc, no, true, null, null, PADRAO_DA_DATA);
		return texto == null ? null : dataDeTexto(erros, loc, texto);
	}

	static @Nullable LocalDate dataDeTexto(Erros erros, List<Object> loc, String texto) {
		try {
			return LocalDate.parse(texto.strip());
		}
		catch (DateTimeParseException invalida) {
			erros.adicionar(loc, "Input should be a valid date or datetime, invalid character in year");
			return null;
		}
	}

	private static @Nullable LocalTime hora(Erros erros, List<Object> loc, @Nullable JsonNode no) {
		if (no == null) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		String texto = Pydantic.texto(erros, loc, no, true, null, null, PADRAO_DA_HORA);
		if (texto == null) {
			return null;
		}
		try {
			return LocalTime.parse(texto);
		}
		catch (DateTimeParseException invalida) {
			erros.adicionar(loc, "informe a hora (HH:MM)");
			return null;
		}
	}

	// --- entrada: corpos ---

	/** O contato do corpo: a conversa (o servidor lê nome e telefone dela) ou o contato novo. */
	record ContatoIn(@Nullable Long conversaId, @Nullable String nome, @Nullable String telefone) {
	}

	record MarcacaoIn(@Nullable Long servicoId, @Nullable String titulo, @Nullable Integer duracaoMin, Instant inicio, Map<Tipo, Long> recursos,
			ContatoIn contato, String observacao,
			boolean encaixe, @Nullable Long compromissoId) {
	}

	record MoverIn(Instant inicio, @Nullable Map<Tipo, Long> recursos, boolean encaixe) {
	}

	record BloqueioIn(@Nullable Long recursoId, Instant inicio, Instant fim, String motivo) {
	}

	private static @Nullable JsonNode corpo(HttpServletRequest requisicao, Erros erros) {
		JsonNode no = Pydantic.corpoJson(requisicao, erros);
		return no == null ? null : Pydantic.objeto(erros, Pydantic.loc("body"), no);
	}

	private static List<Object> loc(Object... partes) {
		var todas = new ArrayList<Object>();
		todas.add("body");
		todas.addAll(List.of(partes));
		return todas;
	}

	private static @Nullable Long inteiroOuNulo(Erros erros, List<Object> loc, JsonNode no) {
		return no.isNull() ? null : Pydantic.inteiro(erros, loc, no, 1, GRANDE);
	}

	/** Os recursos escolhidos ({@code profissional}, {@code sala}, {@code equipamento}: ids); o que faltar é "qualquer um". */
	private static Map<Tipo, Long> recursos(Erros erros, @Nullable JsonNode no) {
		var mapa = new EnumMap<Tipo, Long>(Tipo.class);
		if (no == null || no.isNull()) {
			return mapa;
		}
		if (Pydantic.objeto(erros, loc("recursos"), no) == null) {
			return mapa;
		}
		for (String chave : no.propertyNames()) {
			Tipo tipo = null;
			for (Tipo t : Tipo.values()) {
				if (t.valor().equals(chave)) {
					tipo = t;
				}
			}
			if (tipo == null) {
				erros.adicionar(loc("recursos", chave), "Extra inputs are not permitted");
				continue;
			}
			JsonNode valor = no.get(chave);
			if (valor == null || valor.isNull()) {
				continue;
			}
			Long id = Pydantic.inteiro(erros, loc("recursos", chave), valor, 1, GRANDE);
			if (id != null) {
				mapa.put(tipo, id);
			}
		}
		return mapa;
	}

	private static ContatoIn contato(Erros erros, @Nullable JsonNode no) {
		if (no == null) {
			Pydantic.faltando(erros, loc("contato"));
			return new ContatoIn(null, null, null);
		}
		if (Pydantic.objeto(erros, loc("contato"), no) == null) {
			return new ContatoIn(null, null, null);
		}
		Long conversaId = null;
		String nome = null;
		String telefone = null;
		JsonNode campo;
		if ((campo = no.get("conversa_id")) != null) {
			conversaId = inteiroOuNulo(erros, loc("contato", "conversa_id"), campo);
		}
		if ((campo = no.get("nome")) != null && !campo.isNull()) {
			nome = Pydantic.texto(erros, loc("contato", "nome"), campo, true, 1, 120, null);
		}
		else if (conversaId == null) {
			Pydantic.faltando(erros, loc("contato", "nome"));
		}
		if ((campo = no.get("telefone")) != null && !campo.isNull()) {
			String bruto = Pydantic.texto(erros, loc("contato", "telefone"), campo, true, null, 40, null);
			telefone = bruto == null || bruto.isEmpty() ? null : telefoneEmDigitos(erros, bruto);
		}
		Pydantic.extraProibido(erros, loc("contato"), no, CAMPOS_DO_CONTATO);
		return new ContatoIn(conversaId, nome, telefone);
	}

	/** Só dígitos: com "+" vale o número como veio; sem ele, 10 ou 11 dígitos (DDD e número) levam o 55 do Brasil. De 8 a 20 dígitos. */
	private static @Nullable String telefoneEmDigitos(Erros erros, String bruto) {
		String digitos = bruto.replaceAll("[^0-9]", "");
		if (!bruto.startsWith("+") && (digitos.length() == 10 || digitos.length() == 11)) {
			digitos = "55" + digitos;
		}
		if (digitos.length() < 8 || digitos.length() > 20) {
			erros.adicionar(loc("contato", "telefone"), "informe de 8 a 20 dígitos, ou deixe em branco");
			return null;
		}
		return digitos;
	}

	/** O corpo de marcar; com {@code previa}, aceita também {@code compromisso_id} (a prévia de mover). Livre (sem serviço) exige título e duração. */
	static @Nullable MarcacaoIn lerMarcacao(HttpServletRequest requisicao, ZoneId fuso, boolean previa, Erros erros) {
		JsonNode obj = corpo(requisicao, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		JsonNode no;
		Long servicoId = null;
		if ((no = obj.get("servico_id")) != null) {
			servicoId = inteiroOuNulo(erros, loc("servico_id"), no);
		}
		int antesDoTitulo = erros.tamanho();
		String titulo = null;
		if ((no = obj.get("titulo")) != null && !no.isNull()) {
			titulo = Pydantic.texto(erros, loc("titulo"), no, true, null, 80, null);
		}
		boolean tituloInvalido = erros.tamanho() > antesDoTitulo;
		int antesDaDuracao = erros.tamanho();
		Integer duracao = null;
		if ((no = obj.get("duracao_min")) != null && !no.isNull()) {
			Long v = Pydantic.inteiro(erros, loc("duracao_min"), no, 5, 480);
			duracao = v == null ? null : v.intValue();
		}
		boolean duracaoInvalida = erros.tamanho() > antesDaDuracao;
		if (servicoId == null) {
			if (!tituloInvalido && (titulo == null || titulo.isEmpty())) {
				erros.adicionar(loc("titulo"), "informe o título do compromisso");
			}
			if (!duracaoInvalida && duracao == null) {
				erros.adicionar(loc("duracao_min"), "informe a duração do compromisso");
			}
		}
		Instant inicio = dataEHora(erros, loc("inicio"), obj.get("inicio"), fuso);
		Map<Tipo, Long> recursos = recursos(erros, obj.get("recursos"));
		ContatoIn contato = contato(erros, obj.get("contato"));
		String observacao = "";
		if ((no = obj.get("observacao")) != null && !no.isNull()) {
			String t = Pydantic.texto(erros, loc("observacao"), no, true, null, 300, null);
			observacao = t == null ? "" : t;
		}
		boolean encaixe = false;
		if ((no = obj.get("encaixe")) != null) {
			Boolean b = Pydantic.booleano(erros, loc("encaixe"), no);
			encaixe = b != null && b;
		}
		Long compromissoId = null;
		if (previa && (no = obj.get("compromisso_id")) != null) {
			compromissoId = inteiroOuNulo(erros, loc("compromisso_id"), no);
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, previa ? CAMPOS_DA_PREVIA : CAMPOS_DA_MARCACAO);
		if (erros.tamanho() > antes || inicio == null) {
			return null;
		}
		return new MarcacaoIn(servicoId, titulo, duracao, inicio, recursos, contato, observacao, encaixe, compromissoId);
	}

	static @Nullable MoverIn lerMover(HttpServletRequest requisicao, ZoneId fuso, Erros erros) {
		JsonNode obj = corpo(requisicao, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		Instant inicio = dataEHora(erros, loc("inicio"), obj.get("inicio"), fuso);
		Map<Tipo, Long> recursos = null;
		JsonNode no = obj.get("recursos");
		if (no != null && !no.isNull()) {
			recursos = recursos(erros, no);
		}
		boolean encaixe = false;
		if ((no = obj.get("encaixe")) != null) {
			Boolean b = Pydantic.booleano(erros, loc("encaixe"), no);
			encaixe = b != null && b;
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS_DO_MOVER);
		if (erros.tamanho() > antes || inicio == null) {
			return null;
		}
		return new MoverIn(inicio, recursos == null || recursos.isEmpty() ? null : recursos, encaixe);
	}

	/** {@code {avisar_contato}}: sem o campo vale falso. */
	static boolean lerAvisarContato(HttpServletRequest requisicao, Erros erros) {
		JsonNode obj = corpo(requisicao, erros);
		if (obj == null) {
			return false;
		}
		int antes = erros.tamanho();
		boolean avisar = false;
		JsonNode no = obj.get("avisar_contato");
		if (no != null) {
			Boolean b = Pydantic.booleano(erros, loc("avisar_contato"), no);
			avisar = b != null && b;
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, Set.of("avisar_contato"));
		return erros.tamanho() == antes && avisar;
	}

	/** O corpo de bloquear (e da prévia): "dia inteiro" de uma data até outra (no máximo 60 dias) ou "intervalo" numa data só; o erro vem junto do campo (DAG3.12). */
	static @Nullable BloqueioIn lerBloqueio(HttpServletRequest requisicao, ZoneId fuso, Erros erros) {
		JsonNode obj = corpo(requisicao, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		JsonNode no;
		Long recursoId = null;
		if ((no = obj.get("recurso_id")) != null) {
			recursoId = inteiroOuNulo(erros, loc("recurso_id"), no);
		}
		Boolean diaInteiro = null;
		if ((no = obj.get("dia_inteiro")) != null) {
			diaInteiro = Pydantic.booleano(erros, loc("dia_inteiro"), no);
		}
		else {
			Pydantic.faltando(erros, loc("dia_inteiro"));
		}
		LocalDate de = data(erros, loc("de"), obj.get("de"));
		String motivo = "";
		if ((no = obj.get("motivo")) != null && !no.isNull()) {
			String t = Pydantic.texto(erros, loc("motivo"), no, true, null, 80, null);
			motivo = t == null ? "" : t;
		}
		Instant inicio = null;
		Instant fim = null;
		if (Boolean.TRUE.equals(diaInteiro) && de != null) {
			LocalDate ate = data(erros, loc("ate"), obj.get("ate"));
			if (ate != null && ate.isBefore(de)) {
				erros.adicionar(loc("ate"), "a data final não pode ser antes da inicial");
			}
			else if (ate != null && ChronoUnit.DAYS.between(de, ate) + 1 > DIAS_MAXIMOS_DO_BLOQUEIO) {
				erros.adicionar(loc("ate"), "o bloqueio passa de " + DIAS_MAXIMOS_DO_BLOQUEIO + " dias");
			}
			else if (ate != null) {
				inicio = de.atStartOfDay(fuso).toInstant();
				fim = ate.plusDays(1).atStartOfDay(fuso).toInstant();
			}
		}
		else if (Boolean.FALSE.equals(diaInteiro) && de != null) {
			LocalTime horaInicio = hora(erros, loc("inicio"), obj.get("inicio"));
			LocalTime horaFim = hora(erros, loc("fim"), obj.get("fim"));
			if (horaInicio != null && horaFim != null) {
				if (!horaFim.isAfter(horaInicio)) {
					erros.adicionar(loc("fim"), "o fim precisa ser depois do início");
				}
				else {
					inicio = localParaInstante(erros, loc("inicio"), LocalDateTime.of(de, horaInicio), fuso);
					fim = localParaInstante(erros, loc("fim"), LocalDateTime.of(de, horaFim), fuso);
				}
			}
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS_DO_BLOQUEIO);
		if (erros.tamanho() > antes || inicio == null || fim == null) {
			return null;
		}
		return new BloqueioIn(recursoId, inicio, fim, motivo);
	}
}
