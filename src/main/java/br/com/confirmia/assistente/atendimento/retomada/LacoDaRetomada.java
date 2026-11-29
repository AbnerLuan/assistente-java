package br.com.confirmia.assistente.atendimento.retomada;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EsperaDoLockDoEnvio;
import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.atendimento.memoria.NomeNoTexto;
import br.com.confirmia.assistente.atendimento.envios.Sorteio;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.limites.LimitesDoCliente;
import br.com.confirmia.assistente.base.limites.PortaoDosLimites;
import br.com.confirmia.assistente.canal.Envio;

/**
 * O laço da retomada (VR, D5 e D6): a cada 60 s, em cada cliente ativo e em cada número com a retomada ligada, envia <b>no máximo uma</b> tentativa
 * por volta (o espaçamento de 45 a 180 s entre duas fica no banco, em {@code retomada_config.proximo_envio_em}). O instante de cada tentativa é
 * calculado de novo a cada volta a partir da última mensagem da clínica e das tentativas já reservadas ({@link AgendaDaRetomada}): não há fila de
 * tentativas futuras, então a resposta do contato a cancela só por mudar a última mensagem.
 *
 * <p>
 * Cada tentativa sai pela reserva em {@code retomada_envio} (a chave única faz do {@code INSERT ... ON CONFLICT DO NOTHING} a prova de que sai no
 * máximo uma vez, garantia 6) e pelo {@link EnvioNaConversa} (lock da conversa, com a elegibilidade relida sob o lock; a {@code mensagem_enviada}
 * é gravada antes de soltar o lock, garantia 8). Falha da Evolution vira {@code falhou}; queda entre o envio e a marca vira {@code incerta} e nunca é
 * reenviada. Só texto, nunca mídia nem IA.
 */
@Component
@NoPerfilAtendimento
@EnableConfigurationProperties(PropriedadesDaRetomada.class)
public class LacoDaRetomada {

	private static final Logger log = LoggerFactory.getLogger(LacoDaRetomada.class);

	public static final int INTERVALO_S = 60;
	/** Falhas seguidas do número que o pausam (D5.4). */
	static final int FALHAS_PARA_PAUSAR = 3;
	/** A pausa por falhas (com o número conectado) dura ao menos isto; depois uma volta de prova, com uma falha de folga. */
	static final int PAUSA_POR_FALHAS_MIN = 60;
	/** Reserva 'enviando' mais velha que isto: o processo caiu depois da reserva (a subida marca todas; esta é a rede de proteção). */
	static final int ENVIANDO_VENCIDO_S = 300;
	/** Entre duas tentativas da mesma conversa, no mínimo isto: depois de uma parada longa elas não saem coladas. */
	static final int MINIMO_ENTRE_TENTATIVAS_H = 20;
	/** Uma tentativa só sai se venceu há no máximo isto (anti-ban: a vencida há mais tempo é pulada). */
	static final int ATRASO_MAXIMO_H = 24;
	private static final Set<String> MODOS_QUE_RETOMAM = Set.of("ia_primeiro", "humano_primeiro", "so_fora_do_horario");
	private static final Map<String, DayOfWeek> DIAS = Map.of("seg", DayOfWeek.MONDAY, "ter", DayOfWeek.TUESDAY, "qua", DayOfWeek.WEDNESDAY, "qui",
			DayOfWeek.THURSDAY, "sex", DayOfWeek.FRIDAY, "sab", DayOfWeek.SATURDAY, "dom", DayOfWeek.SUNDAY);

	/** A reserva não foi feita (outro fio chegou antes ou a conversa deixou de ser elegível sob o lock): nada é enviado. */
	private static final class NaoReservada extends RuntimeException {

		NaoReservada() {
			super("reserva não feita");
		}

		@Override
		public synchronized Throwable fillInStackTrace() {
			return this;
		}
	}

	private record Pronta(RepositorioDaRetomada.Candidata conversa, int tentativa, TentativaDaRetomada texto, ZonedDateTime quando) {
	}

	private final RepositorioDaRetomada repositorio;
	private final Clock relogio;
	private final PropriedadesDaRetomada propriedades;
	private final PortaoDosLimites portao;
	private final LimitesDoCliente limites;
	private final ConfigDoAtendimento configs;
	private final EscolhaDoProvedor provedor;
	private final AtomicBoolean avisouProvedor = new AtomicBoolean();
	private final EnvioNaConversa envio;
	private final EstadoDaConversa estado;
	private final EsperaDoLockDoEnvio espera;
	private final Sorteio sorteio;
	private final TransactionTemplate transacao;
	private final PercursoDosClientes percurso;
	private volatile @Nullable NomeNoTexto nomes;

	LacoDaRetomada(RepositorioDaRetomada repositorio, Clock relogio, PropriedadesDaRetomada propriedades, PortaoDosLimites portao,
			LimitesDoCliente limites, ConfigDoAtendimento configs, EscolhaDoProvedor provedor, EnvioNaConversa envio, EstadoDaConversa estado,
			EsperaDoLockDoEnvio espera, Sorteio sorteio, TransactionTemplate transacao, PercursoDosClientes percurso) {
		this.repositorio = repositorio;
		this.relogio = relogio;
		this.propriedades = propriedades;
		this.portao = portao;
		this.limites = limites;
		this.configs = configs;
		this.provedor = provedor;
		this.envio = envio;
		this.estado = estado;
		this.espera = espera;
		this.sorteio = sorteio;
		this.transacao = transacao;
		this.percurso = percurso;
	}

	/** Por método (o construtor está no store do ArchUnit): o {nome} do texto da retomada (spec M, M3). */
	@org.springframework.beans.factory.annotation.Autowired
	void nomes(NomeNoTexto nomes) {
		this.nomes = nomes;
	}

	// --- o que o Agendador chama ---

	/** Uma volta em cada cliente ativo. Devolve quantas retomadas saíram. Desligada, não faz nada (nem lê o banco). */
	public int voltarEmCadaCliente() {
		if (!propriedades.ativo()) {
			return 0;
		}
		var enviadas = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "retomada", cliente -> enviadas.addAndGet(voltar()));
		return enviadas.get();
	}

	/** Uma volta para o laço do {@code Agendador}: a falha vira log e a volta seguinte tenta de novo. False = cancelada (o desligamento): o laço para. */
	public boolean voltarSemFalhar() {
		try {
			voltarEmCadaCliente();
			return true;
		}
		catch (CancellationException parando) {
			return false;
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha no laço da retomada", erro);
			return true;
		}
	}

	/** A recuperação da subida com a falha só no log (a subida segue, como as outras recuperações do {@code Agendador}). */
	public void recuperarNaSubidaSemFalhar() {
		try {
			recuperarNaSubida();
		}
		catch (RuntimeException erro) {
			log.error("Atendimento: falha ao recuperar as retomadas interrompidas", erro);
		}
	}

	/** Na subida, antes do primeiro ciclo: toda reserva 'enviando' vira 'incerta' (ninguém está enviando ainda), em cada cliente ativo. */
	public int recuperarNaSubida() {
		if (!propriedades.ativo()) {
			return 0;
		}
		var incertas = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "recuperação das retomadas", cliente -> {
			int n = repositorio.marcarIncertas(null);
			if (n > 0) {
				log.warn("Retomada: {} envio(s) interrompido(s) pela queda ficam como incertos e nunca serão reenviados", n);
			}
			incertas.addAndGet(n);
		});
		return incertas.get();
	}

	// --- uma volta, no cliente do contexto ---

	/** A retomada só roda com o provedor {@code nuvem} (escopo da VR); com {@code empresa} nada roda e o log diz uma vez. */
	private boolean provedorServe() {
		if (provedor.nuvemAtiva()) {
			return true;
		}
		if (avisouProvedor.compareAndSet(false, true)) {
			log.warn("Retomada: ligada pela chave, mas o provedor é a empresa: a retomada só roda com o provedor nuvem e não faz nada");
		}
		return false;
	}

	/** Uma volta em todos os números ligados do cliente do contexto. */
	public int voltar() {
		if (!propriedades.ativo() || !provedorServe()) {
			return 0;
		}
		repositorio.marcarIncertas(TempoDaRetomada.segundosAtras(relogio, ENVIANDO_VENCIDO_S));
		int enviadas = 0;
		for (long numeroId : repositorio.numerosLigados()) {
			try {
				enviadas += voltaDoNumero(numeroId);
			}
			catch (CancellationException parando) {
				throw parando;
			}
			catch (RuntimeException erro) {
				// A falha de um número não para os outros; nenhum texto de contato vai para o log
				log.error("Retomada: falha na volta do número {}", numeroId, PercursoDosClientes.semMensagem(erro));
			}
		}
		return enviadas;
	}

	private int voltaDoNumero(long numeroId) {
		var numero = repositorio.numero(numeroId);
		if (numero == null || !numero.ativo()) {
			return 0;
		}
		ConfigDaRetomada cfg = repositorio.config(numeroId);
		if (!cfg.ligada()) {
			return 0;
		}
		String agora = TempoDaRetomada.agora(relogio);
		String contatoDesde = TempoDaRetomada.antesDe(relogio, propriedades.idadeMaximaDias());
		// D5.4: número fora do ar pausa a retomada; ao voltar a 'conectado' ela volta numa volta limpa
		if (!"conectado".equals(numero.status())) {
			if (cfg.pausadaPor() == null) {
				pausar(numeroId, cfg.falhasSeguidas(), "numero_" + numero.status(), repositorio.candidatas(numeroId, null, contatoDesde), agora);
			}
			return 0;
		}
		if (cfg.pausadaPor() != null) {
			liberarSePuder(numeroId, cfg, agora);
			return 0;
		}
		ConfigDoAtendimento.Config configDoNumero = configs.config(numeroId);
		if (configDoNumero == null || !MODOS_QUE_RETOMAM.contains(configDoNumero.modo())) {
			return 0;
		}
		if (cfg.proximoEnvioEm() != null && cfg.proximoEnvioEm().compareTo(agora) > 0) {
			return 0;
		}
		// D5.1: no teto de mensagens por hora do cliente a tentativa espera a próxima volta (nunca é cancelada)
		if (portao.proativoBloqueado()) {
			return 0;
		}
		JanelaDaRetomada janela = janela(cfg, configDoNumero);
		// D3: nunca fora da janela, mesmo a tentativa que venceu antes (adiada pelo teto do dia, da hora ou por uma parada do processo)
		if (janela == null || !janela.aberta(ZonedDateTime.now(relogio))) {
			return 0;
		}
		// D5.2: o teto do dia, no dia do fuso do número; passou, a tentativa vai para o dia seguinte
		LocalDate hoje = ZonedDateTime.now(relogio).withZoneSameInstant(janela.fuso()).toLocalDate();
		String doDia = TempoDaRetomada.texto(hoje.atStartOfDay(janela.fuso()), relogio.getZone());
		String doDiaSeguinte = TempoDaRetomada.texto(hoje.plusDays(1).atStartOfDay(janela.fuso()), relogio.getZone());
		if (repositorio.retomadasDoNumero(numeroId, doDia, doDiaSeguinte) >= limites.retomadasPorDia()) {
			return 0;
		}
		ZonedDateTime agoraZ = ZonedDateTime.now(relogio);
		String desde30Dias = TempoDaRetomada.antesDe(relogio, 30);
		var prontas = new ArrayList<Pronta>();
		for (var candidata : repositorio.candidatas(numeroId, null, contatoDesde)) {
			Pronta pronta = prontaDe(candidata, cfg, janela, agoraZ, desde30Dias);
			if (pronta != null) {
				prontas.add(pronta);
			}
		}
		prontas.sort(Comparator.comparing(Pronta::quando).thenComparingLong(p -> p.conversa().conversaId()));
		for (Pronta pronta : prontas) {
			if (enviar(pronta, numero, contatoDesde)) {
				return 1;
			}
		}
		return 0;
	}

	/** A janela e os dias do número, com os feriados do {@code horario_json}; nulo se o fuso ou o horário gravados são inválidos (nada sai). */
	private @Nullable JanelaDaRetomada janela(ConfigDaRetomada cfg, ConfigDoAtendimento.Config config) {
		try {
			ZoneId fuso = ZoneId.of(config.fuso());
			var feriados = new HashSet<LocalDate>();
			String json = config.horarioJson();
			if (JsonDoPythonLido.ler(json == null || json.isEmpty() ? "{}" : json) instanceof Map<?, ?> horario
					&& horario.get("feriados") instanceof List<?> lista) {
				for (Object dia : lista) {
					if (dia instanceof String texto) {
						feriados.add(LocalDate.parse(texto));
					}
				}
			}
			var dias = new HashSet<DayOfWeek>();
			for (String dia : cfg.diasDaSemana()) {
				if (DIAS.containsKey(dia)) {
					dias.add(DIAS.get(dia));
				}
			}
			return new JanelaDaRetomada(fuso, hora(cfg.janelaInicio()), hora(cfg.janelaFim()), dias, feriados);
		}
		catch (RuntimeException invalido) {
			log.warn("Retomada: fuso, horário ou janela inválidos no número {}: nada é enviado", config.numeroId());
			return null;
		}
	}

	private static LocalTime hora(String texto) {
		int minutos = ValidacaoDaRetomada.minutos(texto);
		return LocalTime.of(minutos / 60, minutos % 60);
	}

	/**
	 * A próxima tentativa da conversa, se já venceu e nenhum teto a segura (o do contato, D2; o espaço mínimo entre tentativas). Anti-ban: a tentativa
	 * só sai se venceu há no máximo {@link #ATRASO_MAXIMO_H} h e nunca antes de a retomada ser ligada ou liberada no número ({@code desde}). A que venceu
	 * há mais tempo é <b>pulada</b> (registrada como {@code pulada}, sem envio) e a seguinte da sequência segue o calendário: se ainda está no futuro,
	 * espera; se também está vencida demais, é pulada; se não há mais, a sequência acaba. Assim ligar num número com conversas paradas há semanas, ou
	 * voltar de uma pausa longa, não comprime as tentativas 1, 2 e 3 em dias seguidos.
	 */
	private @Nullable Pronta prontaDe(RepositorioDaRetomada.Candidata candidata, ConfigDaRetomada cfg, JanelaDaRetomada janela, ZonedDateTime agora,
			String desde30Dias) {
		int ultima = repositorio.tentativaMaxima(candidata.conversaId(), candidata.inicioDaSequencia());
		ZonedDateTime inicio = TempoDaRetomada.instante(candidata.inicioDaSequencia(), relogio).withZoneSameInstant(janela.fuso());
		ZonedDateTime limiteInferior = agora.minusHours(ATRASO_MAXIMO_H);
		String desde = desdeDaLigacao(cfg);
		if (desde != null) {
			ZonedDateTime daLigacao = TempoDaRetomada.instante(desde, relogio);
			limiteInferior = daLigacao.isAfter(limiteInferior) ? daLigacao : limiteInferior;
		}
		for (int proxima = ultima + 1; proxima <= cfg.tentativas().size(); proxima++) {
			TentativaDaRetomada tentativa = cfg.tentativas().get(proxima - 1);
			ZonedDateTime vencimento = inicio.plusDays(tentativa.aposDias());
			ZonedDateTime quando = AgendaDaRetomada.instante(vencimento,
					AgendaDaRetomada.sorteioEmMinutos(candidata.conversaId(), candidata.inicioDaSequencia(), proxima), janela);
			if (quando == null || quando.isAfter(agora)) {
				return null;
			}
			if (quando.isBefore(limiteInferior)) {
				repositorio.pular(candidata.conversaId(), candidata.inicioDaSequencia(), proxima, TempoDaRetomada.agora(relogio));
				log.info("Retomada: tentativa {} da conversa {} pulada (venceu há mais de {} h ou antes da ligação)", proxima, candidata.conversaId(),
						ATRASO_MAXIMO_H);
				continue;
			}
			if (repositorio.retomadasDoContato(candidata.conversaId(), desde30Dias) >= propriedades.tetoPorContato30Dias()) {
				return null;
			}
			String ultimaEm = repositorio.ultimaRetomadaEm(candidata.conversaId());
			if (ultima > 0 && ultimaEm != null && TempoDaRetomada.instante(ultimaEm, relogio).plusHours(MINIMO_ENTRE_TENTATIVAS_H).isAfter(agora)) {
				return null;
			}
			return new Pronta(candidata, proxima, tentativa, quando);
		}
		return null;
	}

	/** O mais recente entre a ligação da retomada e a última liberação de pausa; nulo se nenhum está gravado (config anterior à coluna). */
	private static @Nullable String desdeDaLigacao(ConfigDaRetomada cfg) {
		String ligada = cfg.ligadaEm();
		String liberada = cfg.liberadaEm();
		if (ligada == null) {
			return liberada;
		}
		return liberada != null && liberada.compareTo(ligada) > 0 ? liberada : ligada;
	}

	/** True se a tentativa consumiu a volta do número (reservada, com qualquer desfecho, ou o número saiu do ar); false se nada foi reservado. */
	private boolean enviar(Pronta pronta, RepositorioDaRetomada.NumeroDaRetomada numero, String contatoDesde) {
		ConversaDoModulo conversa = repositorio.conversa(pronta.conversa().conversaId());
		if (conversa == null) {
			return false;
		}
		String inicio = pronta.conversa().inicioDaSequencia();
		// Spec M, M3: {nome} vira o nome preferido (ou o do WhatsApp); sem a chave da memória o texto é o da tentativa, byte a byte
		String aplicado = nomes == null ? pronta.texto().texto() : nomes.aplicar(pronta.texto().texto(), conversa);
		if (aplicado == null) {
			// O texto era só {nome} e o contato não tem nome: nada é reservado nem enviado
			return false;
		}
		String texto = aplicado;
		var reservaId = new AtomicLong();
		Runnable reservar = () -> {
			// Sob o lock da conversa: o contato pode ter respondido no meio, e só quem insere a reserva envia
			Long id = transacao.execute(status -> {
				var ainda = repositorio.candidatas(numero.id(), conversa.id(), contatoDesde);
				if (ainda.size() != 1 || !inicio.equals(ainda.getFirst().inicioDaSequencia())) {
					return 0L;
				}
				return repositorio.reservar(conversa.id(), inicio, pronta.tentativa(), TempoDaRetomada.agora(relogio));
			});
			if (id == null || id == 0) {
				throw new NaoReservada();
			}
			reservaId.set(id);
		};
		Function<String, Long> registrar = waMsgId -> estado.registrarRetomada(conversa, numero.instancia(), texto, waMsgId, pronta.tentativa(),
				mensagemId -> repositorio.gravarMensagem(reservaId.get(), mensagemId, waMsgId));
		Envio resultado;
		try {
			resultado = envio.enviarNaConversa(conversa.id(), texto, registrar, espera.espera(), reservar);
		}
		catch (NaoReservada naoReservada) {
			return false;
		}
		catch (EnvioNaConversa.Recusa recusa) {
			// Nada foi reservado nem enviado: a recusa da conversa (ocupada, não autorizada) passa para a próxima conversa da volta, sem gastar o
			// turno do número; só o número indisponível encerra a volta (vale para todas as conversas dele)
			log.info("Retomada: conversa {} não enviada ({})", conversa.id(), recusa.codigo());
			return "numero_indisponivel".equals(recusa.codigo());
		}
		catch (CancellationException interrompida) {
			// O desligamento no meio do envio: a reserva não pode ficar 'enviando' (pode ter saído), então vira incerta antes de subir a interrupção
			if (reservaId.get() != 0) {
				try {
					desfechoDaFalha(reservaId.get(), numero.id(), conversa.id());
				}
				catch (RuntimeException naoGravou) {
					// a subida marca como incerta o que ficar 'enviando'
					log.warn("Retomada: a reserva {} ficou enviando no desligamento (a subida a marca como incerta)", reservaId.get());
				}
			}
			throw interrompida;
		}
		catch (RuntimeException erro) {
			if (reservaId.get() == 0) {
				throw erro;
			}
			// Depois da reserva não se sabe se saiu: incerta (nunca reenviada), conta no freio e agenda o próximo, como qualquer desfecho
			log.error("Retomada: falha no envio da conversa {} depois da reserva; fica incerta", conversa.id(), PercursoDosClientes.semMensagem(erro));
			desfechoDaFalha(reservaId.get(), numero.id(), conversa.id());
			return true;
		}
		desfecho(resultado.ok(), resultado.incerto(), resultado.waMsgId(), reservaId.get(), numero.id(), conversa.id());
		return true;
	}

	private void desfechoDaFalha(long reservaId, long numeroId, long conversaId) {
		desfecho(false, true, null, reservaId, numeroId, conversaId);
	}

	private void desfecho(boolean ok, boolean incerto, @Nullable String waMsgId, long reservaId, long numeroId, long conversaId) {
		transacao.executeWithoutResult(status -> {
			String agora = TempoDaRetomada.agora(relogio);
			if (ok) {
				repositorio.concluir(reservaId, "enviada", waMsgId, agora);
				repositorio.zerarFalhas(numeroId);
			}
			else {
				repositorio.concluir(reservaId, incerto ? "incerta" : "falhou", null, agora);
				int falhas = repositorio.somarFalha(numeroId);
				if (falhas >= FALHAS_PARA_PAUSAR) {
					pausar(numeroId, falhas, "falhas_seguidas", List.of(), agora);
					repositorio.evento(conversaId, "retomada_pausada", dadosDaPausa("falhas_seguidas", falhas), agora);
				}
			}
			// D5.3: o intervalo de 45 a 180 s até a próxima retomada do número, guardado no banco
			repositorio.agendarProximoEnvio(numeroId,
					TempoDaRetomada.depoisDe(relogio, sorteio.randint(propriedades.intervaloMinS(), propriedades.intervaloMaxS())));
		});
	}

	private static Map<String, Object> dadosDaPausa(String motivo, int falhas) {
		var dados = new LinkedHashMap<String, Object>();
		dados.put("motivo", motivo);
		dados.put("falhas_seguidas", falhas);
		return dados;
	}

	private void pausar(long numeroId, int falhas, String motivo, List<RepositorioDaRetomada.Candidata> conversas, String agora) {
		repositorio.pausar(numeroId, falhas, agora);
		log.warn("Retomada: número {} pausado ({}); volta sozinha quando o número voltar ao ar", numeroId, motivo);
		if (!conversas.isEmpty()) {
			repositorio.evento(conversas.getFirst().conversaId(), "retomada_pausada", dadosDaPausa(motivo, falhas), agora);
		}
	}

	/** Pausa por conexão volta na primeira volta com o número 'conectado'; a por falhas, só depois de uma hora, com uma falha de folga. */
	private void liberarSePuder(long numeroId, ConfigDaRetomada cfg, String agora) {
		if (cfg.falhasSeguidas() < FALHAS_PARA_PAUSAR) {
			repositorio.liberar(numeroId, cfg.falhasSeguidas(), agora, TempoDaRetomada.segundosAtras(relogio, ATRASO_MAXIMO_H * 3600L));
			log.info("Retomada: número {} voltou ao ar, a retomada recomeça", numeroId);
			return;
		}
		String desde = cfg.pausadaEm();
		if (desde != null && Duration.between(LocalDateTime.parse(desde), LocalDateTime.parse(agora)).toMinutes() >= PAUSA_POR_FALHAS_MIN) {
			repositorio.liberar(numeroId, FALHAS_PARA_PAUSAR - 1, agora, TempoDaRetomada.segundosAtras(relogio, ATRASO_MAXIMO_H * 3600L));
			log.info("Retomada: número {} sai da pausa por falhas, em prova (mais uma falha e pausa de novo)", numeroId);
		}
	}
}
