package br.com.confirmia.assistente.atendimento.agenda;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AgendaDoNumero;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.RecadoNoCanal;
import br.com.confirmia.assistente.atendimento.memoria.FiltroDeSensiveis;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O aviso e o recado aos clientes pedidos ao agente (spec AGD, DAGD.8 a DAGD.10). O servidor monta a lista a partir de compromissos (nunca de contatos soltos), mostra o texto e quem recebe e só
 * passa ao envio com uma confirmação que ele mesmo lê: o modelo nunca envia nem confirma.
 */
@Component
@NoPerfilAtendimento
class RecadosDaAgenda {

	static final Duration VALIDADE = RecadoNoCanal.VALIDADE_DA_PROPOSTA;
	static final int MAXIMO_DE_PESSOAS = 30;
	static final int MAXIMO_DO_TEXTO = 500;
	static final String RECADO = "recado";
	static final String REMARCADO = "remarcado";
	static final String CANCELADO = "cancelado";

	private static final Set<String> SIM = Set.of("sim", "pode", "pode enviar", "pode mandar", "envia", "confirmo", "ok");
	private static final Set<String> NAO = Set.of("nao", "cancela", "deixa");
	private static final Pattern ACENTOS = Pattern.compile("\\p{M}+");
	private static final Pattern PREFIXO = Pattern.compile("^agenda(?![\\p{L}\\p{Nd}])[\\s,.:;!-]*");
	private static final Pattern CONTROLE = Pattern.compile("[\\p{Cc}\\p{Cf}&&[^\n]]");
	private static final String PERGUNTA_FINAL = "Responda *sim* para enviar ou *não* para cancelar.";

	/** Uma proposta montada e ainda não mostrada: é gravada só depois de a mensagem dela sair. */
	record Proposta(String tipo, String texto, List<RepositorioDeRecados.ItemNovo> itens, String mensagem) {

		@Override
		public String toString() {
			return "Proposta[" + tipo + ", " + itens.size() + " item(ns)]";
		}
	}

	/** Uma remarcação ou um cancelamento que o agente acabou de fazer: cabe oferecer o aviso. */
	record Aviso(String tipo, long compromissoId) {
	}

	/** A conversa de um compromisso, ou por que não escrever a ele. */
	private record Destino(@Nullable Long conversaId, @Nullable String motivo, @Nullable String pessoa) {
	}

	/** Alguém confirmou: o laço não precisa esperar a próxima volta. */
	record RecadoConfirmado(long recadoId) {
	}

	record Conversa(long numeroId, String jid) {
	}

	private final RepositorioDeRecados repositorio;
	private final ConsultasDaAgenda consultas;
	private final ElegibilidadeDoContato contato;
	private final ContatosIgnorados ignorados;
	private final FreiosDaAgenda freios;
	private final JdbcClient jdbc;
	private final ApplicationEventPublisher eventos;
	private final RecadoNoCanal noCanal;
	private final Clock relogio;
	/** Os recados que esta instância confirmou e está enviando: um {@code enviando} fora daqui ficou de uma queda e nunca sai sozinho (DAGD.11). */
	private final Set<Long> emEnvio = ConcurrentHashMap.newKeySet();

	RecadosDaAgenda(RepositorioDeRecados repositorio, ConsultasDaAgenda consultas, ElegibilidadeDoContato contato, ContatosIgnorados ignorados,
			FreiosDaAgenda freios, JdbcClient jdbc, ApplicationEventPublisher eventos, Clock relogio, RecadoNoCanal noCanal) {
		this.noCanal = noCanal;
		this.repositorio = repositorio;
		this.consultas = consultas;
		this.contato = contato;
		this.ignorados = ignorados;
		this.freios = freios;
		this.jdbc = jdbc;
		this.eventos = eventos;
		this.relogio = relogio;
	}

	boolean emEnvio(long recadoId) {
		return emEnvio.contains(recadoId);
	}

	void encerrado(long recadoId) {
		emEnvio.remove(recadoId);
	}

	/** Só para os testes: o que um reinício apaga. */
	void esquecerOsEnvios() {
		emEnvio.clear();
	}

	/** Os itens de cada pessoa, pela chave do telefone (com e sem o nono dígito, em qualquer número), na ordem do horário mais próximo. */
	Map<String, List<RepositorioDeRecados.Item>> porPessoa(List<RepositorioDeRecados.Item> itens) {
		var pessoas = new LinkedHashMap<String, List<RepositorioDeRecados.Item>>();
		for (var item : itens) {
			Conversa c = conversa(item.conversaId());
			pessoas.computeIfAbsent(c == null ? "conversa " + item.conversaId() : ElegibilidadeDoContato.chave(c.jid()), k -> new ArrayList<>()).add(item);
		}
		return pessoas;
	}

	// --- a montagem ---

	private static boolean ativo(Situacao s) {
		return s == Situacao.PENDENTE || s == Situacao.MARCADO || s == Situacao.CONFIRMADO;
	}

	/** O texto de um recado serve? Nulo se serve; senão o código. */
	static @Nullable String problemaDoTexto(String texto) {
		if (texto.isEmpty() || texto.codePointCount(0, texto.length()) > MAXIMO_DO_TEXTO || CONTROLE.matcher(texto).find()) {
			return "argumentos_invalidos";
		}
		return FiltroDeSensiveis.sensivel(texto) ? "recado_sensivel" : null;
	}

	private Destino destino(Compromisso c, List<Long> numerosDaAgenda) {
		Long conversaId = c.conversaId();
		Conversa conversa = conversaId == null ? null : conversa(conversaId);
		if (conversaId == null || conversa == null || !numerosDaAgenda.contains(conversa.numeroId())) {
			return new Destino(null, "sem WhatsApp ligado", null);
		}
		String motivo = motivoDeNaoEscrever(conversa.numeroId(), conversaId, conversa.jid());
		return new Destino(motivo == null ? conversaId : null, motivo, ElegibilidadeDoContato.chave(conversa.jid()));
	}

	/** A conversa individual, autorizada e com telefone a que a agenda pode escrever; nulo se não serve. */
	@Nullable
	Conversa conversa(long conversaId) {
		return jdbc.sql("SELECT numero_id, jid FROM conversa WHERE id = ? AND tipo_jid = 'individual' AND autorizada AND destino_tipo = 'MODULO' "
				+ "AND jid LIKE '%@s.whatsapp.net'").param(conversaId).query((rs, i) -> new Conversa(rs.getLong("numero_id"), rs.getString("jid"))).optional()
				.orElse(null);
	}

	/** Bloqueado, ignorado, sem interesse ou fora da restrição de teste (spec RT); nulo se pode. */
	@Nullable
	String motivoDeNaoEscrever(long numeroId, long conversaId, String jid) {
		if (ignorados.restrito(numeroId, jid)) {
			return "fora da restrição de teste";
		}
		return contato.motivoDaConversa(numeroId, conversaId, jid).map(m -> switch (m) {
			case ElegibilidadeDoContato.IA_DESLIGADA -> "ignorado";
			case ElegibilidadeDoContato.SEM_INTERESSE -> "pediu para não receber";
			default -> "bloqueado";
		}).orElse(null);
	}

	private String quando(Compromisso c, ZoneId fuso) {
		return TextosDoGrupo.horario(c.inicio(), fuso);
	}

	private static String nome(Compromisso c) {
		String n = FerramentasDoGrupo.nomeSeguro(c.contatoNome());
		return n.isEmpty() ? "sem nome" : n;
	}

	static String comNome(String texto, String contato) {
		return texto.replace("{nome}", TextosDaAgenda.primeiroNome(FerramentasDoGrupo.nomeSeguro(contato)));
	}

	/**
	 * A proposta de recado aos compromissos ativos e futuros do filtro. Sem nenhum destinatário não há proposta: {@code mensagem} explica. {@code ids} nulo é o dia todo do filtro; um id que não está
	 * nele é {@code nao_encontrado}.
	 */
	Proposta recado(AgendaDoNumero agenda, String texto, LocalDate data, @Nullable Periodo periodo, @Nullable Long recursoId, @Nullable Set<Long> ids) {
		ZoneId fuso = ZoneId.of(agenda.fuso());
		Instant agora = relogio.instant();
		List<Long> numeros = consultas.numerosDaAgenda(agenda.agendaId());
		var compromissos = consultas.compromissos(data, data, recursoId, false).stream().map(CompromissoVisto::compromisso)
				.filter(c -> c.agendaId() == agenda.agendaId() && ativo(c.situacao()) && c.inicio().isAfter(agora))
				.filter(c -> periodo == null || periodo.contem(c.inicio().atZone(fuso).getHour()))
				.filter(c -> ids == null || ids.contains(c.id()))
				.toList();
		if (ids != null && compromissos.size() != ids.size()) {
			throw new ErroDaAgenda("nao_encontrado");
		}
		var itens = new ArrayList<RepositorioDeRecados.ItemNovo>();
		Map<String, List<String>> horarios = new LinkedHashMap<>();
		Map<String, String> nomes = new LinkedHashMap<>();
		var fora = new ArrayList<String>();
		var destinos = new LinkedHashMap<Compromisso, Destino>();
		compromissos.forEach(c -> destinos.put(c, destino(c, numeros)));
		// A pessoa que não pode receber por uma conversa não recebe pela outra
		Map<String, String> recusadas = new LinkedHashMap<>();
		destinos.values().forEach(d -> {
			String pessoa = d.pessoa();
			String motivo = d.motivo();
			if (pessoa != null && motivo != null) {
				recusadas.put(pessoa, motivo);
			}
		});
		destinos.forEach((c, d) -> {
			Long conversaId = d.conversaId();
			String pessoa = d.pessoa();
			String motivo = pessoa != null && recusadas.containsKey(pessoa) ? recusadas.get(pessoa) : d.motivo();
			if (conversaId == null || pessoa == null || motivo != null) {
				fora.add("- " + nome(c) + " (" + quando(c, fuso) + "): " + motivo);
				return;
			}
			horarios.computeIfAbsent(pessoa, k -> new ArrayList<>()).add(quando(c, fuso));
			nomes.putIfAbsent(pessoa, nome(c));
			itens.add(new RepositorioDeRecados.ItemNovo(c.id(), conversaId, c.inicio()));
		});
		if (horarios.size() > MAXIMO_DE_PESSOAS) {
			return new Proposta(RECADO, texto, List.of(),
					"São " + horarios.size() + " pessoas e o limite é " + MAXIMO_DE_PESSOAS + ". Divida por período ou por profissional.");
		}
		var s = new StringBuilder();
		if (itens.isEmpty()) {
			s.append("Não achei quem possa receber esse recado: nada será enviado.");
		}
		else {
			s.append("📣 Recado pronto para enviar:\n\"").append(texto).append('"');
			if (texto.contains("{nome}")) {
				String primeiro = nomes.values().iterator().next();
				s.append("\nExemplo para ").append(primeiro).append(": \"").append(comNome(texto, primeiro)).append('"');
			}
			s.append("\nRecebem (").append(horarios.size()).append("):");
			horarios.forEach((pessoa, h) -> s.append("\n- ").append(nomes.get(pessoa)).append(" (").append(String.join(", ", h)).append(')'));
		}
		if (!fora.isEmpty()) {
			s.append("\nFicam de fora (").append(fora.size()).append("):\n").append(String.join("\n", fora));
		}
		if (!itens.isEmpty()) {
			s.append('\n').append(PERGUNTA_FINAL);
		}
		return new Proposta(RECADO, texto, itens, s.toString());
	}

	/** A oferta do aviso de uma remarcação ou de um cancelamento: vazia quando o compromisso não tem conversa ligada; sem itens quando a pessoa não pode receber (a mensagem diz por quê). */
	Optional<Proposta> oferta(AgendaDoNumero agenda, Aviso aviso) {
		Compromisso c = consultas.compromisso(aviso.compromissoId()).compromisso();
		if (c.conversaId() == null) {
			return Optional.empty();
		}
		String quandoCompleto = consultas.textoDoCompromisso(c);
		String texto = REMARCADO.equals(aviso.tipo()) ? TextosDaAgenda.remarcado(quandoCompleto) : TextosDaAgenda.cancelado(quandoCompleto);
		Destino d = destino(c, consultas.numerosDaAgenda(agenda.agendaId()));
		Long conversaId = d.conversaId();
		if (conversaId == null) {
			return Optional.of(new Proposta(aviso.tipo(), texto, List.of(), "Não dá para avisar " + nome(c) + " pelo WhatsApp: " + d.motivo() + "."));
		}
		return Optional.of(new Proposta(aviso.tipo(), texto, List.of(new RepositorioDeRecados.ItemNovo(c.id(), conversaId, c.inicio())),
				"Quer que eu avise " + nome(c) + "? Vou enviar:\n\"" + texto + "\"\n" + PERGUNTA_FINAL));
	}

	// --- a proposta e a confirmação ---

	void mostrada(long numeroId, String canalJid, Proposta p, @Nullable String waMsgId, @Nullable String pedidaPor) {
		Instant agora = relogio.instant();
		repositorio.gravar(numeroId, canalJid, p.tipo(), p.texto(), p.itens(), waMsgId, pedidaPor, agora, agora.plus(VALIDADE));
		noCanal.propostaGravada(numeroId, canalJid);
	}

	void descartar(long numeroId, String canalJid) {
		repositorio.descartar(numeroId, canalJid, relogio.instant());
	}

	private static boolean comPrefixo(String texto) {
		return PREFIXO
				.matcher(ACENTOS.matcher(Normalizer.normalize(texto, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT).replace("*", "").strip())
				.find();
	}

	private static String normalizar(String texto) {
		String t = ACENTOS.matcher(Normalizer.normalize(texto, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT).replace("*", "").strip();
		return PREFIXO.matcher(t).replaceFirst("").replaceAll("[.!]+$", "").replaceAll("\\s+", " ").strip();
	}

	/** "sim", "não" ou nulo (outra coisa): só a mensagem inteira vale, sem acento, maiúscula, asterisco nem ponto final, com ou sem o "agenda" na frente. */
	static @Nullable Boolean lerConfirmacao(String texto) {
		String t = normalizar(texto);
		return SIM.contains(t) ? Boolean.TRUE : NAO.contains(t) ? Boolean.FALSE : null;
	}

	private static String pedirCitacao(boolean privado) {
		return "Para eu enviar o recado, responda citando a mensagem da proposta ou escreva \"" + (privado ? "enviar recado" : "agenda sim") + "\".";
	}

	/**
	 * A resposta a uma confirmação ou recusa da proposta aberta do canal; vazio se o texto não é uma delas, não há proposta ou a mensagem cita outra coisa (segue para o modelo como mensagem comum).
	 */
	Optional<String> confirmar(AgendaDoNumero agenda, long numeroId, String canalJid, String texto, @Nullable String citadaId, boolean privado,
			@Nullable String participante, @Nullable Instant enviadaEm) {
		boolean porExtenso = privado && "enviar recado".equals(normalizar(texto));
		Boolean sim = porExtenso ? Boolean.TRUE : lerConfirmacao(texto);
		if (sim == null) {
			return Optional.empty();
		}
		Instant agora = relogio.instant();
		var recado = repositorio.aberta(numeroId, canalJid, agora).orElse(null);
		if (recado == null || (citadaId != null && !citadaId.equals(recado.propostaWaMsgId()))) {
			return Optional.empty();
		}
		// No grupo, o "sim" solto só vale de quem pediu; outro participante confirma citando a proposta ou escrevendo "agenda sim" (DAGD.9)
		boolean explicito = citadaId != null || porExtenso || (!privado && comPrefixo(texto));
		if (sim && !privado && !explicito && (participante == null || !participante.equals(recado.pedidaPor()))) {
			return Optional.empty();
		}
		// Sem citação, só vale o que foi escrito depois de a proposta sair: um "pode" que esperava na fila (ou num reprocesso) não viu o texto. Em segundos, e o mesmo segundo não vale
		if (sim && citadaId == null && (enviadaEm == null || !enviadaEm.isAfter(recado.criadoEm().truncatedTo(ChronoUnit.SECONDS)))) {
			return Optional.of(pedirCitacao(privado));
		}
		// Depois da proposta o canal recebeu outra mensagem nossa: o "sim" solto pode ser a resposta a ela
		if (sim && !explicito && (!recado.simSolto() || !noCanal.naProposta(numeroId, canalJid))) {
			return Optional.of(pedirCitacao(privado));
		}
		if (!sim) {
			repositorio.descartar(numeroId, canalJid, agora);
			return Optional.of("Certo, não enviei nada.");
		}
		ZoneId fuso = ZoneId.of(agenda.fuso());
		String ate = TextosDaAgenda.horaDe(recado.expiraEm(), fuso);
		if (!freios.dentroDaJanela(agora, fuso)) {
			return Optional.of("Agora não dá: as mensagens aos clientes só saem das " + freios.abre() + " às " + freios.fecha()
					+ ". Nada foi enviado; a proposta vale até " + ate + ".");
		}
		var itens = repositorio.itens(recado.id());
		for (var item : itens) {
			Conversa c = conversa(item.conversaId());
			if (c != null && freios.tetoAtingido(agora, fuso, c.numeroId())) {
				return Optional.of("O limite de mensagens de hoje foi atingido. Nada foi enviado; a proposta vale até " + ate + ".");
			}
		}
		// Antes de mudar o estado: o laço nunca vê um "enviando" que não esteja na lista
		boolean marcado = emEnvio.add(recado.id());
		if (!repositorio.iniciarEnvio(recado.id(), agora, !explicito)) {
			if (marcado) {
				emEnvio.remove(recado.id());
			}
			// Saiu uma mensagem nossa entre a leitura e a mudança: continua aberta, e só a confirmação explícita vale
			return !explicito && repositorio.aberta(numeroId, canalJid, agora).isPresent() ? Optional.of(pedirCitacao(privado)) : Optional.empty();
		}
		eventos.publishEvent(new RecadoConfirmado(recado.id()));
		int pessoas = porPessoa(itens).size();
		return Optional.of("Certo, vou enviar para " + pessoas + (pessoas == 1 ? " pessoa" : " pessoas") + " e aviso quando terminar.");
	}
}
