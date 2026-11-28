package br.com.confirmia.assistente.base.avisos;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.avisos.ModelosDeAvisoJuridico.DocumentoAceito;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.email.CotaDeEmail.Classe;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.equipe.provisionamento.EmailDeLogin;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;
import jakarta.annotation.PreDestroy;

/**
 * A confirmação de cada aceite de termos por e-mail (spec J, D2): lista os documentos que a ação gravou, a versão de cada um e o link da versão aceita
 * ({@code /api/conta/termos/{documento}/{versao}}, a rota pública da spec C). Vai para o e-mail do usuário que aceitou (o login dele) e, no aceite manual da equipe, que não
 * tem usuário, para o do responsável do cliente. Quem chama manda só os ids das linhas <b>novas</b>: reaceitar o que já existe não envia nada. A leitura roda no contexto do
 * cliente de quem chama; o envio roda numa thread própria, <b>sem contexto</b> (a cota do e-mail fica na camada da equipe, que não se abre dentro de um cliente), e uma falha
 * só loga: o aceite já está gravado e a resposta da rota já foi dada. {@code Idempotency-Key} {@code aceite:<id da primeira linha>}. Atrás da chave
 * {@code assistente.avisos-juridicos.ativo}.
 */
@Component
public class ConfirmacaoDoAceite {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final JdbcClient jdbc;
	private final RepositorioDeAvisos avisos;
	private final DocumentosVigentes termos;
	private final EnvioDeEmail envio;
	private final boolean ativo;
	private final String endereco;
	private final ExecutorService executor = Executors.newFixedThreadPool(2, r -> {
		var thread = new Thread(r, "confirmacao-do-aceite");
		thread.setDaemon(true);
		return thread;
	});

	ConfirmacaoDoAceite(JdbcClient jdbc, RepositorioDeAvisos avisos, DocumentosVigentes termos, EnvioDeEmail envio,
			@Value("${assistente.avisos-juridicos.ativo:false}") boolean ativo,
			@Value("${assistente.conta.endereco-publico:https://app.deuretorno.com.br}") String endereco) {
		this.jdbc = jdbc;
		this.avisos = avisos;
		this.termos = termos;
		this.envio = envio;
		this.ativo = ativo;
		this.endereco = endereco.strip().replaceAll("/+$", "");
	}

	@PreDestroy
	void parar() {
		executor.shutdown();
	}

	/** Os ids dos aceites do usuário no cliente do contexto (os que a verificação do cadastro acabou de gravar). */
	public List<Long> dosAceitesDoUsuario(long usuarioId) {
		return jdbc.sql("SELECT id FROM aceite WHERE usuario_id = ? ORDER BY id").param(usuarioId).query(Long.class).list();
	}

	/**
	 * Confirma as linhas de {@code aceite} de ids dados, do cliente do contexto. Nunca lança: o aceite não se desfaz por causa do e-mail.
	 *
	 * @param idsNovos os ids das linhas que a ação criou (vazio: nada a confirmar)
	 */
	public void confirmar(List<Long> idsNovos) {
		if (!ativo || idsNovos.isEmpty()) {
			return;
		}
		try {
			var linhas = jdbc.sql("SELECT id, usuario_id, documento, versao FROM aceite WHERE id IN (:ids) ORDER BY id").param("ids", idsNovos)
					.query((rs, i) -> new Linha(rs.getLong("id"), rs.getObject("usuario_id", Long.class), rs.getString("documento"), rs.getString("versao")))
					.list();
			if (linhas.isEmpty()) {
				return;
			}
			Long usuario = linhas.getFirst().usuarioId();
			String login = (usuario != null ? avisos.loginDe(usuario) : avisos.loginDoResponsavel()).orElse(null);
			String para = login == null ? null : EmailDeLogin.normalizar(login);
			if (para == null) {
				LOG.warn("Confirmação do aceite não enviada: quem aceitou (cliente {}) não tem e-mail",
						ContextoDoCliente.atual().map(Object::toString).orElse("?"));
				return;
			}
			var documentos = new ArrayList<DocumentoAceito>();
			for (Linha l : linhas) {
				String titulo = termos.vigente(l.documento()).map(d -> d.titulo()).orElse(l.documento());
				documentos.add(new DocumentoAceito(titulo, l.versao(), endereco + "/api/conta/termos/" + l.documento() + "/" + l.versao()));
			}
			var email = ModelosDeAvisoJuridico.confirmacaoDoAceite(para, documentos, "aceite:" + linhas.getFirst().id());
			executor.execute(() -> {
				try {
					envio.enviar(email, Classe.CADASTRO);
				}
				catch (RuntimeException falhou) {
					LOG.warn("Confirmação do aceite {} não saiu (o aceite está gravado)", email.chaveDeIdempotencia());
				}
			});
		}
		catch (RuntimeException falhou) {
			LOG.warn("Confirmação do aceite não preparada (o aceite está gravado): {}", falhou.getClass().getSimpleName());
		}
	}

	private record Linha(long id, @Nullable Long usuarioId, String documento, String versao) {
	}
}
