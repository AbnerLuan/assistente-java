package br.com.confirmia.assistente.atendimento;

import java.util.HashSet;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.atendimento.retomada.ContatosDaRetomada;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.TextoGravavel;
import br.com.confirmia.assistente.numeros.banco.Lids;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * O módulo de atendimento (modulos/atendimento/__init__.py e os ganchos de tarefas.py:75-98), perfil ATENDIMENTO. Registra tudo o
 * que o cliente e o atendente escrevem em cada celular corporativo e mantém o estado da conversa (ia | humano | silenciada).
 *
 * <p>
 * O número com papel 'comandos' (spec 27) não tem conversa nem fluxo de cliente: aqui entram só os dois ganchos de leitura que o
 * impedem de abrir conversa; o tratamento do que os colaboradores mandam a ele é da spec 13 ({@link ComandoDoColaborador}).
 */
@Component
@NoPerfilAtendimento
public class ModuloAtendimento {

	private final EstadoDaConversa estado;
	private final ConfigDoAtendimento configs;
	private final ComandosDoAtendente comandos;
	private final RepositorioDeNumeros numeros;
	private ContatosIgnorados ignorados;
	private ContatosDaRetomada retomada;

	ModuloAtendimento(EstadoDaConversa estado, ConfigDoAtendimento configs, ComandosDoAtendente comandos,
			RepositorioDeNumeros numeros) {
		this.estado = estado;
		this.configs = configs;
		this.comandos = comandos;
		this.numeros = numeros;
	}

	/** Por método, como a retomada: a lista de números que a IA não responde é da G3 e o módulo continua construído do mesmo jeito. */
	@Autowired
	void ignorados(ContatosIgnorados ignorados) {
		this.ignorados = ignorados;
	}

	/** Por método (não pelo construtor): a retomada é da fatia VR e o módulo continua construído do mesmo jeito sem ela. */
	@Autowired
	void retomada(ContatosDaRetomada retomada) {
		this.retomada = retomada;
	}

	/** A conversa do número com o jid, ou null (garantia 3: nunca só pelo jid). */
	public ConversaDoModulo conversaPorJid(long numeroId, String jid) {
		return estado.conversaPorJid(numeroId, jid);
	}

	public ConversaDoModulo abrirConversa(Numero numero, String jid, String apelido) {
		return estado.abrirConversa(numero.id(), numero.instancia(), jid, apelido);
	}

	/** Roda sob o lock da conversa (processador). */
	public void tratar(ConversaDoModulo conversa, Numero numero, Entrada recebida) {
		// o PostgreSQL não grava NUL em texto: sai antes de registrar (os comandos já leram o texto cru)
		Entrada entrada = recebida.comTexto(TextoGravavel.semNul(recebida.texto()), recebida.tipo());
		if (entrada.deMim()) {
			estado.registrarAtendente(conversa, numero.instancia(), entrada);
		}
		else {
			if (ContextoDoCliente.suspenso()) {
				// Cliente suspenso (spec F4, D14): grava a mensagem e para; nenhum agendamento (nada será respondido quando ele voltar a ativo)
				if (estado.registrarCliente(conversa, entrada)) {
					// Só a detecção de "não quero" (VR, D4): marca o contato, sem responder nada
					retomada.aoReceberSuspenso(conversa, entrada.texto());
				}
				return;
			}
			// No Python, registrar_cliente e agendar_resposta não têm await no meio: nenhum outro fio vê a mensagem sem o agendamento
			// Uma falha no agendamento não desfaz a mensagem do cliente (no Python registrar_cliente já commitou): grava e depois repropaga
			var falha = new RuntimeException[1];
			estado.emTransacao(() -> {
				// Já registrada (reprocesso do webhook, D17): a resposta já foi agendada na primeira vez
				if (!estado.registrarCliente(conversa, entrada)) {
					return;
				}
				// Contato da lista "a IA não responde" (spec G, G3): a mensagem fica na conversa, mas nada é agendado, e a retomada nem o vê
				if (ignorados.ignorado(conversa.numeroId(), conversa.jid())) {
					ignorados.registrarEvento(conversa.id());
					return;
				}
				// A resposta do contato encerra a retomada, e "não quero" a para (VR, D4 e D7); desligada, não faz nada
				retomada.aoReceber(conversa, entrada.texto());
				try {
					estado.agendarResposta(conversa);
				}
				catch (RuntimeException erro) {
					falha[0] = erro;
				}
			});
			if (falha[0] != null) {
				throw falha[0];
			}
		}
	}

	/** Mensagem do atendente no chat com o próprio número (processador, sob o lock desse chat). */
	public void comandoConsigoMesmo(Numero numero, String jidProprio, String texto) {
		comandos.tratar(numero.id(), numero.instancia(), jidProprio, texto);
	}

	public boolean numeroDeComandos(long numeroId) {
		Long id = configs.numeroDeComandosId();
		return id != null && id == numeroId;
	}

	private static String digitos(String telefone) {
		return telefone == null ? "" : telefone.replaceAll("[^0-9]", "");
	}

	private Set<String> formas(String telefone) {
		return telefone == null || telefone.isEmpty() ? Set.of() : new HashSet<>(comandos.formasDoTelefone(telefone));
	}

	/**
	 * O chat com o número de comandos, visto de outro número do bot (o celular corporativo): pelo telefone (com e sem o nono dígito)
	 * ou pelo LID dele.
	 */
	public boolean jidEDoNumeroDeComandos(String jid) {
		Long numeroId = configs.numeroDeComandosId();
		Numero numero = numeroId == null ? null : numeros.achar(numeroId).orElse(null);
		if (numero == null) {
			return false;
		}
		String telefone = Jids.telefoneDoJid(jid);
		if (telefone != null) {
			Set<String> doJid = formas(telefone);
			Set<String> doNumero = formas(digitos(numero.telefone()));
			if (doJid.stream().anyMatch(doNumero::contains)) {
				return true;
			}
		}
		String lid = Jids.identidade(Lids.normalizarLid(numero.botLid()));
		return lid != null && lid.equals(Jids.identidade(jid));
	}

	/** O gancho do número criado (spec 02): a linha de configuração, sem duplicar o INSERT. */
	public void numeroCriado(long numeroId) {
		configs.garantirConfig(numeroId);
	}

	/** O gancho da subida: uma linha de configuração para cada número que ainda não tem. */
	public void aoSubir() {
		configs.garantirConfigs();
	}
}
