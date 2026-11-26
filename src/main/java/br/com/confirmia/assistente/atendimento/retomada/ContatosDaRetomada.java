package br.com.confirmia.assistente.atendimento.retomada;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O que a mensagem do contato muda na retomada (D4 e D7). A resposta do contato é, por si, o cancelamento: o laço calcula a próxima tentativa a
 * partir da última mensagem, então ela deixa de vir sem nenhuma linha a cancelar. Aqui só ficam o evento {@code retomada_respondida}, a marca
 * "sem retomada" (as palavras de saída, ou a IA com {@code sem_interesse}) e a volta pelo "quero receber". Com {@code assistente.retomada.ativo}
 * desligado nada acontece. Roda no savepoint de uma transação aninhada: uma falha aqui nunca derruba a gravação da mensagem do contato.
 */
@Component
@NoPerfilAtendimento
@EnableConfigurationProperties(PropriedadesDaRetomada.class)
public class ContatosDaRetomada {

	private static final Logger log = LoggerFactory.getLogger(ContatosDaRetomada.class);
	/** "Responderam" conta o contato que escreve até este tempo depois da retomada (D8). */
	static final int RESPOSTA_ATE_DIAS = 7;

	private final RepositorioDaRetomada repositorio;
	private final Clock relogio;
	private final PropriedadesDaRetomada propriedades;
	private final PalavrasDeSaida palavras;
	private TransactionTemplate aninhada;

	ContatosDaRetomada(RepositorioDaRetomada repositorio, Clock relogio, PropriedadesDaRetomada propriedades, PalavrasDeSaida palavras) {
		this.repositorio = repositorio;
		this.relogio = relogio;
		this.propriedades = propriedades;
		this.palavras = palavras;
	}

	@Autowired(required = false)
	void transacoes(PlatformTransactionManager gerente) {
		var modelo = new TransactionTemplate(gerente);
		modelo.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
		this.aninhada = modelo;
	}

	private void emSavepoint(Runnable acao) {
		Supplier<Object> corpo = () -> {
			acao.run();
			return null;
		};
		try {
			if (aninhada == null) {
				corpo.get();
			}
			else {
				aninhada.execute(status -> corpo.get());
			}
		}
		catch (RuntimeException erro) {
			log.error("Retomada: falha ao tratar a mensagem do contato na conversa (a mensagem foi gravada): {}", erro.getClass().getSimpleName());
		}
	}

	/** A mensagem nova do contato (já gravada, nunca a reentrega do webhook): resposta à retomada, "não quero" e "quero receber". */
	public void aoReceber(ConversaDoModulo conversa, String texto) {
		if (!propriedades.ativo()) {
			return;
		}
		emSavepoint(() -> {
			String agora = TempoDaRetomada.agora(relogio);
			if (palavras.pedeParaVoltar(texto)) {
				repositorio.tirarMarca(conversa.numeroId(), conversa.jid());
			}
			String retomadaEm = repositorio.retomadaSemResposta(conversa.id(), TempoDaRetomada.antesDe(relogio, RESPOSTA_ATE_DIAS));
			if (retomadaEm != null) {
				var dados = new LinkedHashMap<String, Object>();
				dados.put("retomada_em", retomadaEm);
				repositorio.evento(conversa.id(), "retomada_respondida", dados, agora);
			}
			if (palavras.pedeSaida(texto)) {
				marcar(conversa, "palavra", agora);
			}
		});
	}

	/** Com o cliente suspenso: só a palavra de saída marca o contato (origem {@code palavra}); nada é respondido nem cancelado. */
	public void aoReceberSuspenso(ConversaDoModulo conversa, String texto) {
		if (!propriedades.ativo() || !palavras.pedeSaida(texto)) {
			return;
		}
		emSavepoint(() -> marcar(conversa, "palavra", TempoDaRetomada.agora(relogio)));
	}

	/** A IA disse, em {@code decidir}, que o contato não quer mais receber mensagens (D4). */
	public void marcarSemInteresseDaIa(long conversaId) {
		if (!propriedades.ativo()) {
			return;
		}
		emSavepoint(() -> {
			ConversaDoModulo conversa = repositorio.conversa(conversaId);
			if (conversa != null) {
				marcar(conversa, "ia", TempoDaRetomada.agora(relogio));
			}
		});
	}

	private void marcar(ConversaDoModulo conversa, String origem, String agora) {
		if (repositorio.marcarSemRetomada(conversa.numeroId(), conversa.jid(), origem, agora)) {
			var dados = new LinkedHashMap<String, Object>();
			dados.put("origem", origem);
			repositorio.evento(conversa.id(), "retomada_recusada", dados, agora);
		}
	}
}
