package br.com.confirmia.assistente.atendimento.agenda;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AgendaDoNumero;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.RecursoComUso;
import br.com.confirmia.assistente.agenda.ServicoComUso;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.VisaoDaConfiguracao;
import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor;
import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.atendimento.ProcessadorDoModulo;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.tempo.PrazoTotal;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.CanalDoNumero.Citacao;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.webhook.Transcritor;
import br.com.confirmia.assistente.custos.RegistroDeUso;
import br.com.confirmia.assistente.custos.TabelaDePrecos;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import br.com.confirmia.assistente.painel.ModeloComFerramentaForcada;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O pedido da equipe no grupo (AG7, DG7.3 a DG7.7): registra o comando em {@code agenda_comando} (só quem inseriu segue), respeita o limite de 60 por hora por grupo, roda o laço de até 5 voltas com as ferramentas
 * do grupo (a última volta é sempre {@code responder}) e responde no grupo citando o comando, sob o lock {@code (número, grupo)} e a trava de envio, com a resposta reservada antes de enviar (nunca refeita). O texto
 * da equipe vai ao modelo (necessário) e nunca é gravado nem vai a log; o que uma escrita fez é montado pelo servidor. Cada chamada ao modelo grava {@code uso} do tipo {@code agenda_comando}.
 */
@Component
@NoPerfilAtendimento
public class AgendaPeloGrupo {

	private static final Logger log = LoggerFactory.getLogger(AgendaPeloGrupo.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	static final String TIPO_DE_USO = "agenda_comando";
	static final int MAX_VOLTAS = 5;
	static final int LIMITE_POR_HORA = 60;
	static final int MAXIMO_DO_COMANDO = 2000;
	static final int MAX_TOKENS = 1024;
	static final String JID_DO_PRIVADO = "agenda-privado";

	static final String AUDIO_NAO_ENTENDIDO = "Não consegui entender o áudio. Pode escrever?";

	/** O áudio ainda não baixado: a chave da mensagem e a duração informada. */
	record Audio(JsonNode chave, @Nullable Double segundos) {

		@Override
		public String toString() {
			return "Audio[" + segundos + "]";
		}
	}

	/**
	 * O pedido já aceito pela {@link EntradaDoGrupo}. {@code canalJid} é o grupo ou o privado de quem opera; {@code citada} é a nossa pergunta que o texto está respondendo (nulo no comando novo) e
	 * {@code citadaId} a mensagem citada, seja qual for. {@code semPrefixo}: grupo em que toda mensagem chega aqui (e a conversa que não é pedido fica sem resposta). O texto é vazio no áudio.
	 */
	record Pedido(long numeroId, AgendaDoNumero agenda, String canalJid, String waMsgId, @Nullable String participante, String texto, @Nullable String citada,
			@Nullable String citadaId, boolean privado, boolean semPrefixo, @Nullable Audio audio) {

		Pedido comTexto(String transcrito) {
			return new Pedido(numeroId, agenda, canalJid, waMsgId, participante, transcrito, citada, citadaId, privado, semPrefixo, audio);
		}

		@Override
		public String toString() {
			return "Pedido[número " + numeroId + "]";
		}
	}

	private record Desfecho(String codigo, String texto, boolean pergunta, int voltas, double custoUsd, RecadosDaAgenda.@Nullable Proposta proposta) {

		Desfecho(String codigo, String texto, boolean pergunta, int voltas, double custoUsd) {
			this(codigo, texto, pergunta, voltas, custoUsd, null);
		}
	}

	/** O desfecho da mensagem de grupo que não era um pedido: nada é enviado. */
	private static final String IGNORADO = "ignorado";

	private final ConsultasDaAgenda consultas;
	private final FerramentasDoGrupo ferramentas;
	private final RepositorioDeComandos comandos;
	private final ConfigDoAtendimento configs;
	private final EscolhaDoProvedor provedor;
	private final NumerosDoAgendador numeros;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private final RegistroDeUso uso;
	private final TabelaDePrecos precos;
	private final ClienteAnthropic cliente;
	private final Clock relogio;
	private final Duration prazoTotal;
	private final RecadosDaAgenda recados;
	private final br.com.confirmia.assistente.atendimento.RecadoNoCanal recadoNoCanal;
	private final MemoriaDoCanal memoria;
	private final Transcritor transcritor;

	AgendaPeloGrupo(ConsultasDaAgenda consultas, FerramentasDoGrupo ferramentas, RepositorioDeComandos comandos, ConfigDoAtendimento configs,
			EscolhaDoProvedor provedor,
			NumerosDoAgendador numeros, LocksDeConversa locks, TravasDeEnvio travas, RegistroDeUso uso, TabelaDePrecos precos,
			@Qualifier("clienteDaNuvem") ClienteAnthropic cliente, Clock relogio, @Value("${assistente.atendimento.prazo-total:300s}") Duration prazoTotal,
			RecadosDaAgenda recados, MemoriaDoCanal memoria, Transcritor transcritor, br.com.confirmia.assistente.atendimento.RecadoNoCanal recadoNoCanal) {
		this.consultas = consultas;
		this.ferramentas = ferramentas;
		this.comandos = comandos;
		this.configs = configs;
		this.provedor = provedor;
		this.numeros = numeros;
		this.locks = locks;
		this.travas = travas;
		this.uso = uso;
		this.precos = precos;
		this.cliente = cliente;
		this.relogio = relogio;
		this.prazoTotal = prazoTotal;
		this.recadoNoCanal = recadoNoCanal;
		this.recados = recados;
		this.memoria = memoria;
		this.transcritor = transcritor;
	}

	// --- a entrada ---

	/** Trata o pedido. Nunca lança (a não ser o cancelamento): o que der errado vira a resposta fixa de falha, uma vez. Nada do texto vai a log. */
	void tratar(Pedido p) {
		Instant agora = relogio.instant();
		OptionalLong aberto = comandos.abrir(p.numeroId(), p.canalJid(), p.waMsgId(), agora);
		if (aberto.isEmpty()) {
			log.info("Agenda pelo grupo: comando repetido (número {}): nada a refazer", p.numeroId());
			return;
		}
		long id = aberto.getAsLong();
		try {
			seguir(p, id, agora);
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda pelo grupo: falha no comando {} ({})", id, falha.getClass().getSimpleName());
			responder(p, id, new Desfecho("erro", TextosDoGrupo.FALHA, false, 0, 0));
		}
	}

	private void seguir(Pedido p, long id, Instant agora) {
		if (comandos.naUltimaHora(p.numeroId(), p.canalJid(), agora) > LIMITE_POR_HORA) {
			if (comandos.limiteJaAvisado(p.numeroId(), p.canalJid(), agora)) {
				comandos.concluir(id, "limite", 0, 0, relogio.instant());
				log.info("Agenda pelo grupo: comando {} acima do limite por hora: ignorado", id);
				return;
			}
			responder(p, id, new Desfecho("limite", TextosDoGrupo.LIMITE, false, 0, 0));
			return;
		}
		if (p.audio() != null) {
			String transcrito = transcrever(p, p.audio());
			if (transcrito.isEmpty()) {
				responder(p, id, new Desfecho("recusado", AUDIO_NAO_ENTENDIDO, false, 0, 0));
				return;
			}
			p = p.comTexto(transcrito);
		}
		// Comando longo demais não vai ao modelo (custo e injeção): a equipe é pedida a escrever mais curto (decisão da AG7)
		if (p.texto().codePointCount(0, p.texto().length()) > MAXIMO_DO_COMANDO) {
			responder(p, id, new Desfecho("recusado", TextosDoGrupo.COMANDO_LONGO, false, 0, 0));
			return;
		}
		// A confirmação é lida aqui, pelo servidor: o modelo não é chamado e não tem como confirmar (DAGD.9)
		var confirmada = recados.confirmar(p.agenda(), p.numeroId(), p.canalJid(), p.texto(), p.citadaId(), p.privado(), p.participante());
		if (confirmada.isPresent()) {
			responder(p, id, new Desfecho("executado", confirmada.get(), false, 0, 0));
			return;
		}
		Desfecho desfecho = laco(p);
		if (IGNORADO.equals(desfecho.codigo())) {
			comandos.concluir(id, IGNORADO, desfecho.voltas(), desfecho.custoUsd(), relogio.instant());
			return;
		}
		responder(p, id, desfecho);
	}

	/** O texto do áudio, ou vazio (longo demais, sem duração ou falha). O transcrito não é gravado nem vai a log. */
	private String transcrever(Pedido p, Audio audio) {
		Double segundos = audio.segundos();
		CanalDoNumero canal = numeros.canal(p.numeroId());
		if (segundos == null || segundos < 0 || segundos > ProcessadorDoModulo.LIMITE_AUDIO_SEGUNDOS || canal == null) {
			return "";
		}
		try {
			byte[] bytes = canal.baixarMidia(audio.chave());
			String texto = bytes.length > 0 ? transcritor.transcrever(bytes) : null;
			return texto == null ? "" : texto.strip();
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (Exception falha) {
			log.warn("Agenda: falha ao baixar ou transcrever o áudio (número {}, {})", p.numeroId(), falha.getClass().getSimpleName());
			return "";
		}
	}

	// --- o laço ---

	private String modelo(long numeroId) {
		String gravado = configs.config(numeroId).iaModelo();
		return gravado == null || gravado.isEmpty() || !ModeloComFerramentaForcada.aceita(gravado) ? IaNaNuvem.MODELO_PADRAO : gravado;
	}

	private Desfecho laco(Pedido p) {
		if (!provedor.nuvemAtiva() || !provedor.configurado()) {
			log.warn("Agenda pelo grupo: sem IA na nuvem configurada (número {})", p.numeroId());
			return new Desfecho("erro", TextosDoGrupo.FALHA, false, 0, 0);
		}
		String modelo = modelo(p.numeroId());
		var cancelavel = new ClienteAnthropic.Cancelavel();
		var contexto = new FerramentasDoGrupo.Contexto(p.numeroId(), p.agenda());
		var estado = new Andamento();
		try {
			return PrazoTotal.executar(prazoTotal, () -> rodar(p, modelo, contexto, cancelavel, estado), cancelavel::cancelar);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
			throw new CancellationException("comando do grupo interrompido");
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (TimeoutException | IOException | RuntimeException falha) {
			log.warn("Agenda pelo grupo: falha do modelo no número {} ({})", p.numeroId(), falha.getClass().getSimpleName());
			return new Desfecho("erro", TextosDoGrupo.FALHA, false, estado.voltas, estado.custo.sum());
		}
		catch (Exception outra) {
			log.warn("Agenda pelo grupo: falha no número {} ({})", p.numeroId(), outra.getClass().getSimpleName());
			return new Desfecho("erro", TextosDoGrupo.FALHA, false, estado.voltas, estado.custo.sum());
		}
	}

	/** O que o laço já fez (lido pelo chamador se o prazo estoura no meio). */
	private static final class Andamento {

		volatile int voltas;
		final java.util.concurrent.atomic.DoubleAdder custo = new java.util.concurrent.atomic.DoubleAdder();
	}

	private Desfecho rodar(Pedido p, String modelo, FerramentasDoGrupo.Contexto contexto, ClienteAnthropic.Cancelavel cancelavel, Andamento estado)
			throws IOException {
		var mensagens = new ArrayList<Object>();
		mensagens.add(Map.of("role", "user", "content", conteudoDoUsuario(p)));
		var escritas = new ArrayList<String>();
		var recusas = new ArrayList<String>();
		String listagem = null;
		RecadosDaAgenda.Aviso aviso = null;
		int certas = 0;
		int erradas = 0;
		int escritasFeitas = 0;
		for (int volta = 1; volta <= MAX_VOLTAS; volta++) {
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("model", modelo);
			corpo.put("max_tokens", MAX_TOKENS);
			corpo.put("system", RegrasDoGrupo.TEXTO);
			corpo.put("messages", List.copyOf(mensagens));
			corpo.put("tools", FerramentasDoGrupo.definicoes());
			var escolha = new LinkedHashMap<String, Object>();
			if (volta == MAX_VOLTAS) {
				escolha.put("type", "tool");
				escolha.put("name", FerramentasDoGrupo.RESPONDER);
			}
			else {
				escolha.put("type", "any");
			}
			escolha.put("disable_parallel_tool_use", true);
			corpo.put("tool_choice", escolha);
			corpo.put("thinking", Map.of("type", "disabled"));
			JsonNode resposta = cliente.criar(JSON.valueToTree(corpo), cancelavel);
			estado.voltas = volta;
			estado.custo.add(custo(modelo, resposta));
			// No privado o jid é o telefone da pessoa: o custo é registrado sem ele
			uso.registrarSemConversa(modelo, TIPO_DE_USO, resposta.path("usage"), p.privado() ? JID_DO_PRIVADO : p.canalJid());
			JsonNode chamada = umaFerramenta(resposta);
			if (chamada == null) {
				return new Desfecho("fora_do_contrato", TextosDoGrupo.FALHA, false, volta, estado.custo.sum());
			}
			String nome = chamada.get("name").asString();
			if (FerramentasDoGrupo.RESPONDER.equals(nome)) {
				return fechar(p, chamada.get("input"), escritas, recusas, listagem, aviso, certas, erradas, volta, estado.custo.sum());
			}
			// Um recado novo substitui o que estava aberto, mesmo que a montagem dele falhe (um "sim" depois nunca manda o antigo)
			if (FerramentasDoGrupo.RECADO.equals(nome)) {
				recados.descartar(p.numeroId(), p.canalJid());
			}
			// Ação em lote ou não pedida exige a confirmação da equipe: uma escrita por pedido; a seguinte volta como confirmacao_necessaria, sem executar
			boolean escrita = FerramentasDoGrupo.ESCRITAS.contains(nome);
			var resultado = escrita && escritasFeitas >= 1 ? FerramentasDoGrupo.Resultado.erro("confirmacao_necessaria")
					: ferramentas.executar(contexto, nome, chamada.get("input"));
			if (escrita && !resultado.deuErro()) {
				escritasFeitas++;
				recados.descartar(p.numeroId(), p.canalJid());
			}
			if (resultado.aviso() != null) {
				aviso = resultado.aviso();
			}
			var proposta = resultado.proposta();
			if (proposta != null) {
				// O recado termina o pedido: a mensagem é a do servidor e o modelo não a reescreve
				var linhas = new ArrayList<String>(escritas);
				linhas.addAll(recusas);
				linhas.add(proposta.mensagem());
				boolean ha = !proposta.itens().isEmpty();
				return new Desfecho(ha ? "pergunta" : "recusado", String.join("\n", linhas), ha, volta, estado.custo.sum(), ha ? proposta : null);
			}
			if (resultado.deuErro()) {
				erradas++;
			}
			else {
				certas++;
			}
			if (resultado.linha() != null) {
				switch (resultado.tipoDaLinha()) {
					case ESCRITA -> escritas.add(resultado.linha());
					case RECUSA -> recusas.add(resultado.linha());
					case LISTAGEM -> listagem = resultado.linha();
					default -> {
					}
				}
			}
			mensagens.add(Map.of("role", "assistant", "content", JSON.convertValue(resposta.get("content"), List.class)));
			var bloco = new LinkedHashMap<String, Object>();
			bloco.put("type", "tool_result");
			bloco.put("tool_use_id", chamada.get("id").asString());
			bloco.put("content", JSON.writeValueAsString(resultado.conteudo()));
			if (resultado.erroDeUso()) {
				bloco.put("is_error", true);
			}
			mensagens.add(Map.of("role", "user", "content", List.of(bloco)));
		}
		return new Desfecho("fora_do_contrato", TextosDoGrupo.FALHA, false, MAX_VOLTAS, estado.custo.sum());
	}

	/** O {@code responder} conferido (texto de 1 a 600, pergunta booleana) e a resposta final: o que o servidor fez, mais o texto do modelo quando é pergunta ou quando nada foi feito. */
	private Desfecho fechar(Pedido p, JsonNode entrada, List<String> escritas, List<String> recusas, @Nullable String listagem,
			RecadosDaAgenda.@Nullable Aviso aviso, int certas, int erradas, int volta, double custo) {
		if (entrada == null || !entrada.isObject() || !entrada.path("texto").isString() || !entrada.path("pergunta").isBoolean()) {
			return new Desfecho("fora_do_contrato", TextosDoGrupo.FALHA, false, volta, custo);
		}
		for (String campo : entrada.propertyNames()) {
			if (!"texto".equals(campo) && !"pergunta".equals(campo) && !"ignorar".equals(campo)) {
				return new Desfecho("fora_do_contrato", TextosDoGrupo.FALHA, false, volta, custo);
			}
		}
		// Só no grupo sem prefixo e sem nada feito (DAGD.3); fora disso a marca não vale
		if (p.semPrefixo() && entrada.path("ignorar").asBoolean(false) && certas == 0 && erradas == 0) {
			return new Desfecho(IGNORADO, "", false, volta, custo);
		}
		String texto = entrada.get("texto").asString().strip();
		int tamanho = texto.codePointCount(0, texto.length());
		boolean pergunta = entrada.get("pergunta").asBoolean();
		if (tamanho < 1 || tamanho > 600) {
			return new Desfecho("fora_do_contrato", TextosDoGrupo.FALHA, false, volta, custo);
		}
		var linhas = new ArrayList<String>(escritas);
		linhas.addAll(recusas);
		if (escritas.isEmpty() && listagem != null) {
			linhas.add(listagem);
		}
		String resposta;
		if (linhas.isEmpty()) {
			resposta = texto;
		}
		else {
			resposta = String.join("\n", linhas) + (pergunta ? "\n" + texto : "");
		}
		String codigo = pergunta ? "pergunta" : certas == 0 && erradas > 0 ? "recusado" : "executado";
		var oferta = aviso == null ? null : recados.oferta(p.agenda(), aviso).orElse(null);
		if (oferta != null) {
			// A oferta do servidor toma o lugar da pergunta do modelo: um "sim" só pode querer dizer uma coisa
			var comOferta = new ArrayList<String>(escritas);
			comOferta.addAll(recusas);
			comOferta.add(oferta.mensagem());
			boolean ha = !oferta.itens().isEmpty();
			return new Desfecho(ha ? "pergunta" : "executado", String.join("\n", comOferta), ha, volta, custo, ha ? oferta : null);
		}
		return new Desfecho(codigo, resposta, pergunta, volta, custo);
	}

	private double custo(String modelo, JsonNode resposta) {
		JsonNode usage = resposta.get("usage");
		try {
			return usage == null || !usage.isObject() ? 0 : precos.custoUsd(modelo, usage);
		}
		catch (RuntimeException semPreco) {
			return 0;
		}
	}

	/** A única chamada de ferramenta da resposta, ou nulo (texto solto, corte, duas chamadas, nome fora da lista). */
	private static @Nullable JsonNode umaFerramenta(JsonNode resposta) {
		JsonNode parada = resposta.get("stop_reason");
		if (parada != null && parada.isString() && "max_tokens".equals(parada.asString())) {
			return null;
		}
		JsonNode conteudo = resposta.get("content");
		if (conteudo == null || !conteudo.isArray()) {
			return null;
		}
		JsonNode achado = null;
		int chamadas = 0;
		for (JsonNode bloco : conteudo) {
			JsonNode tipo = bloco.get("type");
			if (tipo != null && tipo.isString() && "tool_use".equals(tipo.asString())) {
				chamadas++;
				achado = bloco;
			}
		}
		if (achado == null || chamadas != 1 || !achado.path("name").isString() || !achado.path("id").isString()
				|| !FerramentasDoGrupo.NOMES.contains(achado.get("name").asString()) || !achado.path("input").isObject()) {
			return null;
		}
		return achado;
	}

	// --- o que o modelo lê ---

	private static String escapar(String texto) {
		return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private String conteudoDoUsuario(Pedido p) {
		var s = new StringBuilder(contexto(p.agenda())).append('\n');
		s.append("<canal>").append(p.privado() ? "conversa privada" : p.semPrefixo() ? "grupo sem prefixo" : "grupo").append("</canal>\n");
		var recentes = memoria.recentes(p.numeroId(), p.canalJid());
		if (!recentes.isEmpty()) {
			s.append("<conversa_recente>\n");
			recentes.forEach(t -> s.append("<pedido>").append(escapar(t.pedido())).append("</pedido>\n<resposta>").append(escapar(t.resposta()))
					.append("</resposta>\n"));
			s.append("</conversa_recente>\n");
		}
		if (p.citada() != null) {
			s.append("<pergunta_anterior>").append(escapar(p.citada())).append("</pergunta_anterior>\n");
		}
		return s.append("<comando>").append(escapar(p.texto())).append("</comando>").toString();
	}

	private static final List<String> SEMANA = List.of("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo");

	/** O {@code <contexto>}: agora no fuso da agenda, o calendário de 14 dias, os serviços ativos, os profissionais, as salas e os aparelhos ativos, com os ids. */
	String contexto(AgendaDoNumero agenda) {
		VisaoDaConfiguracao visao = consultas.configuracao();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		var agora = relogio.instant().atZone(fuso);
		LocalDate hoje = agora.toLocalDate();
		var fechados = consultas.diasSemExpediente(hoje, hoje.plusDays(13));
		var s = new StringBuilder("<contexto>\n");
		s.append("agora: ").append(SEMANA.get(agora.getDayOfWeek().getValue() - 1)).append(", ")
				.append(String.format("%02d/%02d/%d %02d:%02d", agora.getDayOfMonth(), agora.getMonthValue(), agora.getYear(), agora.getHour(),
						agora.getMinute()))
				.append(" (").append(agenda.fuso()).append(")\n");
		s.append("calendário:\n");
		for (int i = 0; i < 14; i++) {
			LocalDate d = hoje.plusDays(i);
			s.append("- ").append(d).append(' ').append(SEMANA.get(d.getDayOfWeek().getValue() - 1)).append(fechados.contains(d) ? " (fechado)" : "")
					.append('\n');
		}
		s.append("serviços:\n");
		for (ServicoComUso sv : visao.servicos()) {
			if (sv.servico().ativo()) {
				s.append("- id ").append(sv.servico().id()).append(": ").append(escapar(sv.servico().nome())).append(" (").append(sv.servico().duracaoMin())
						.append(" min)\n");
			}
		}
		for (Tipo tipo : Tipo.values()) {
			s.append(switch (tipo) {
				case PROFISSIONAL -> "profissionais:\n";
				case SALA -> "salas:\n";
				case EQUIPAMENTO -> "aparelhos:\n";
			});
			for (RecursoComUso r : visao.recursos()) {
				if (r.recurso().ativo() && r.recurso().tipo() == tipo) {
					s.append("- id ").append(r.recurso().id()).append(": ").append(escapar(r.recurso().nome())).append('\n');
				}
			}
		}
		return s.append("</contexto>").toString();
	}

	// --- a recuperação ---

	/** Depois de uma queda: o comando sem resposta recebe a resposta fixa de falha (a reserva garante uma vez), sem citar o comando (o id da mensagem não foi guardado). */
	void falharDaRecuperacao(long id, long numeroId, String grupoJid) {
		comandos.desfecho(id, "erro");
		if (!comandos.reservarResposta(id)) {
			comandos.concluir(id, "erro", 0, 0, relogio.instant());
			return;
		}
		try {
			CanalDoNumero canal = numeros.canal(numeroId);
			Envio envio = canal == null || numeros.parado(numeroId) ? null
					: locks.comLock(numeroId, grupoJid, () -> travas.comTrava(grupoJid, numeroId, TextosDoGrupo.FALHA, () -> {
						recadoNoCanal.falamos(numeroId, grupoJid);
						return enviarSemCitar(canal, grupoJid);
					}));
			if (envio != null && envio.ok()) {
				comandos.respostaEnviada(id, null);
			}
		}
		finally {
			comandos.concluir(id, "erro", 0, 0, relogio.instant());
		}
	}

	/** Uma mensagem solta ao canal (o relatório do recado e o aviso de tipo não aceito), sob o lock e a trava de envio. Nulo se o número está fora. */
	@Nullable
	Envio dizer(long numeroId, String canalJid, String texto) {
		CanalDoNumero canal = numeros.canal(numeroId);
		if (canal == null || numeros.parado(numeroId)) {
			return null;
		}
		return locks.comLock(numeroId, canalJid, () -> travas.comTrava(canalJid, numeroId, texto, () -> {
			recadoNoCanal.falamos(numeroId, canalJid);
			return enviarSolto(canal, canalJid, texto);
		}));
	}

	@SuppressWarnings("NullAway")
	private static Envio enviarSolto(CanalDoNumero canal, String jid, String texto) {
		return canal.enviarTexto(jid, texto, null);
	}

	@SuppressWarnings("NullAway")
	private static Envio enviarSemCitar(CanalDoNumero canal, String grupoJid) {
		return canal.enviarTexto(grupoJid, TextosDoGrupo.FALHA, null);
	}

	// --- a resposta ---

	/** Reserva a resposta (no máximo uma por comando), envia citando o comando e conclui. Nunca lança (a não ser o cancelamento). */
	private void responder(Pedido p, long id, Desfecho d) {
		try {
			// O modelo perguntou outra coisa: um "sim" agora responde a ela, saia a pergunta ou não
			if (d.pergunta() && d.proposta() == null) {
				recados.descartar(p.numeroId(), p.canalJid());
			}
			if (!comandos.reservarResposta(id)) {
				comandos.concluir(id, d.codigo(), d.voltas(), d.custoUsd(), relogio.instant());
				return;
			}
			Envio envio = enviar(p, d.texto(), d.proposta());
			if (envio != null && envio.ok()) {
				comandos.respostaEnviada(id, d.pergunta() ? envio.waMsgId() : null);
				if (!p.texto().isEmpty()) {
					memoria.lembrar(p.numeroId(), p.canalJid(), p.texto(), d.texto());
				}
			}
			else {
				log.error("Agenda pelo grupo: a resposta do comando {} não saiu", id);
			}
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda pelo grupo: falha ao responder o comando {} ({})", id, falha.getClass().getSimpleName());
		}
		comandos.concluir(id, d.codigo(), d.voltas(), d.custoUsd(), relogio.instant());
	}

	private @Nullable Envio enviar(Pedido p, String texto, RecadosDaAgenda.@Nullable Proposta proposta) {
		CanalDoNumero canal = numeros.canal(p.numeroId());
		if (canal == null || numeros.parado(p.numeroId())) {
			return null;
		}
		// No áudio a citação não repete o transcrito (ele não é gravado em lugar nenhum)
		var citacao = new Citacao(p.waMsgId(), p.participante(), p.audio() != null ? "🎤 Áudio" : p.texto());
		return locks.comLock(p.numeroId(), p.canalJid(),
				() -> travas.comTrava(p.canalJid(), p.numeroId(), texto, () -> {
					recadoNoCanal.falamos(p.numeroId(), p.canalJid());
					Envio envio = enviarCitando(canal, p, texto, citacao);
					// Gravada ainda sob a trava: nenhuma outra mensagem nossa cabe entre a proposta sair e ela valer
					if (envio.ok() && proposta != null) {
						guardar(p, proposta, envio);
					}
					return envio;
				}));
	}

	private void guardar(Pedido p, RecadosDaAgenda.Proposta proposta, Envio envio) {
		try {
			recados.mostrada(p.numeroId(), p.canalJid(), proposta, envio.waMsgId(), p.privado() ? null : p.participante());
		}
		catch (RuntimeException falha) {
			log.error("Agenda: a proposta de recado do número {} não foi gravada ({})", p.numeroId(), falha.getClass().getSimpleName());
		}
	}

	/** A resposta ao grupo não tem conversa: {@code conversa_id} nulo em {@code mensagem_enviada}, como o aviso de transferência. */
	@SuppressWarnings("NullAway") // o contrato do canal aceita conversa nula (grupo interno sem linha em conversa)
	private static Envio enviarCitando(CanalDoNumero canal, Pedido p, String texto, Citacao citacao) {
		return canal.enviarTexto(p.canalJid(), texto, null, citacao);
	}
}
