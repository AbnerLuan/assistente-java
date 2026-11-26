package br.com.confirmia.assistente.agentes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.limites.PortaoDosLimites;
import br.com.confirmia.assistente.conversas.RepositorioDoHistorico;
import br.com.confirmia.assistente.canal.ContextoDaMensagem;
import br.com.confirmia.assistente.canal.ConversaDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import java.util.Set;

/**
 * O destino AGENTE sem LLM (agentes.responder até antes do carimbo_agora, agentes.py:1027-1081): agente inexistente ou
 * inativo, comandos, limite diário e as recusas de imagem. O resto vai para o {@link CerebroDoAgente} (spec 10). Roda sob o
 * lock da conversa; todo envio sai pelo canal do contexto, que confere a origem antes.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class RespostaDoAgente {

	private static final Logger log = LoggerFactory.getLogger(RespostaDoAgente.class);
	private static final int LIMITE_IMAGEM_BYTES = 5 * 1024 * 1024;
	private static final Set<String> TIPOS_IMAGEM = Set.of("image/jpeg", "image/png", "image/gif", "image/webp");

	private final JdbcClient jdbc;
	private final ComandosDoWhatsapp comandos;
	private final LimiteDiario limite;
	private final CerebroDoAgente cerebro;
	private final PortaoDosLimites limites;
	private final RepositorioDoHistorico historico;
	private final SystemPromptDoAgente prompt;

	RespostaDoAgente(JdbcClient jdbc, ComandosDoWhatsapp comandos, LimiteDiario limite, CerebroDoAgente cerebro, PortaoDosLimites limites,
			RepositorioDoHistorico historico, SystemPromptDoAgente prompt) {
		this.historico = historico;
		this.prompt = prompt;
		this.jdbc = jdbc;
		this.comandos = comandos;
		this.limite = limite;
		this.cerebro = cerebro;
		this.limites = limites;
	}

	/**
	 * A mensagem de um cliente suspenso (spec F4, D14): só grava no histórico da conversa, como o turno gravaria a fala do usuário, e para. Nenhum comando, limite,
	 * imagem baixada, chamada à IA, envio nem "digitando". Quando o cliente volta a {@code ativo} nada é respondido por ela: o próximo turno só a lê como contexto.
	 */
	public void gravarSemResponder(ContextoDaMensagem ctx, Entrada entrada) {
		var conversa = ctx.conversa();
		// As mesmas conferências do responder antes de gravar: agente ausente ou inativo, e imagem de tipo que ele recusaria, não gravam nada
		if (!agenteAtivo(conversa)) {
			return;
		}
		boolean grupo = "grupo".equals(conversa.tipoJid());
		boolean imagem = "imagem".equals(entrada.tipo());
		if (imagem && !TIPOS_IMAGEM.contains(entrada.mimetype())) {
			return;
		}
		// Em grupo, só admin usa comandos (como no responder): o texto de um não-admin que parece comando é fala normal e grava
		if (!imagem && (!grupo || ehAdmin(entrada.autorJid())) && ComandosDoWhatsapp.pareceComando(entrada.texto())) {
			// Comando de memória: não rodou (suspenso) e não vira fala do usuário no histórico
			return;
		}
		historico.gravarMensagem(conversa.id(), "user", EscritaDoHistorico.conteudoDoUsuario(entrada, grupo, prompt.carimboAgora()), entrada.autorJid(),
				entrada.autorNome());
	}

	public void responder(ContextoDaMensagem ctx, Entrada entrada) {
		var conversa = ctx.conversa();
		var canal = ctx.canal();
		long id = conversa.id();
		String jid = conversa.jid();
		if (!agenteAtivo(conversa)) {
			log.warn("Conversa {} aponta para o agente {}, inexistente ou inativo", jid,
					conversa.destinoId() == null ? "None" : conversa.destinoId());
			return;
		}
		boolean grupo = "grupo".equals(conversa.tipoJid());

		// Em grupo, só admin usa comandos; dos outros, a mensagem segue como texto normal
		if (!"imagem".equals(entrada.tipo()) && (!grupo || ehAdmin(entrada.autorJid()))) {
			String respostaDoComando;
			try {
				respostaDoComando = comandos.executar(id, entrada.texto());
			}
			catch (Exception erro) {
				log.error("Falha no comando", erro);
				respostaDoComando = "Deu problema ao executar o comando.";
			}
			if (respostaDoComando != null) {
				canal.enviarTexto(jid, respostaDoComando, id);
				return;
			}
		}

		// Antes de baixar imagem ou chamar o cérebro; comandos e lembretes continuam funcionando
		boolean bloqueada;
		try {
			bloqueada = limite.atingido(conversa, canal);
		}
		catch (Exception erro) {
			// Sem conseguir somar o gasto, responde: o webhook não para por causa do controle de custo
			log.error("Falha ao conferir o limite diário de {}", jid, erro);
			bloqueada = false;
		}
		if (bloqueada) {
			return;
		}

		// Custo de IA do mês do cliente (spec F3, D14): no PESSOAL só registra o aviso; o turno responde mesmo estourado
		try {
			limites.custoEstourado();
		}
		catch (Exception erro) {
			log.error("Falha ao conferir o limite de custo do mês de {}", jid, erro);
		}

		byte[] imagem = null;
		if ("imagem".equals(entrada.tipo())) {
			if (!TIPOS_IMAGEM.contains(entrada.mimetype())) {
				canal.enviarTexto(jid, "Esse formato de imagem eu não consigo ler.", id);
				return;
			}
			try {
				imagem = canal.baixarMidia(entrada.key());
			}
			catch (Exception erro) {
				log.error("Falha ao baixar a imagem", erro);
				canal.enviarTexto(jid, "Não consegui baixar a imagem. Tenta mandar de novo.", id);
				return;
			}
			if (imagem.length > LIMITE_IMAGEM_BYTES) {
				canal.enviarTexto(jid, "Imagem grande demais: o máximo é 5 MB.", id);
				return;
			}
		}
		cerebro.continuar(ctx, entrada, imagem);
	}

	private boolean agenteAtivo(ConversaDaMensagem conversa) {
		Boolean ativo = conversa.destinoId() == null ? null
				: jdbc.sql("SELECT ativo FROM agente WHERE id = ?").param(conversa.destinoId())
						.query((rs, i) -> rs.getBoolean(1)).optional().orElse(null);
		return ativo != null && ativo;
	}

	/** db.eh_admin: autor inválido vira "" e nunca pode casar com uma linha admin inserida à mão. */
	private boolean ehAdmin(String jid) {
		if (jid == null || jid.isEmpty()) {
			return false;
		}
		return jdbc.sql("SELECT 1 FROM admin WHERE jid = ?").param(jid).query(Integer.class).optional().isPresent();
	}
}
