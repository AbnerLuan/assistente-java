package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * A verificação do e-mail (spec C, C2, D2, D5 e D9): consome o link de uso único e cria, numa transação do banco ({@code equipe.verificar_cadastro}), o cliente {@code pendente}, a
 * conta, o primeiro usuário (login = e-mail, sem permissão, {@code trocar_senha = false}), a identidade de e-mail verificada e os aceites com a data e o IP originais. Dois pedidos
 * com o mesmo token criam um cliente só: o código é consumido por {@code UPDATE ... WHERE usado_em IS NULL}. Token vencido, usado, desconhecido ou fora da forma: vazio (a rota responde
 * {@code 410 link_vencido}). Logs só com ids.
 */
@Component
public class Verificacao {

	/** O cliente e o usuário que a verificação criou. */
	public record ClienteVerificado(long clienteId, long usuarioId) {
	}

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final RepositorioDeCadastro repositorio;
	private final PropriedadesDaConta propriedades;
	private final Clock relogio;

	Verificacao(RepositorioDeCadastro repositorio, PropriedadesDaConta propriedades, Clock relogio) {
		this.repositorio = repositorio;
		this.propriedades = propriedades;
		this.relogio = relogio;
	}

	public Optional<ClienteVerificado> verificar(String token) {
		if (!CodigoDeUsoUnico.formaValida(token)) {
			return Optional.empty();
		}
		OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		try {
			var feito = ContextoDoCliente
					.naCamadaDaEquipe(() -> repositorio.verificar(CodigoDeUsoUnico.hash(token), agora, propriedades.nichos().getFirst()));
			feito.ifPresent(v -> LOG.info("Pré-cadastro verificado: cliente {} pendente criado (usuário {})", v.clienteId(), v.usuarioId()));
			return feito.map(v -> new ClienteVerificado(v.clienteId(), v.usuarioId()));
		}
		catch (DuplicateKeyException emailJaVirouConta) {
			// Outro pré-cadastro do mesmo e-mail foi verificado antes: nada nasce, e este link não serve mais
			LOG.warn("Verificação recusada: o e-mail já virou conta");
			return Optional.empty();
		}
	}
}
