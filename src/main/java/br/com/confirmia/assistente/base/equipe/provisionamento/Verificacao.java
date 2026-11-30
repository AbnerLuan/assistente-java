package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.avisos.ConfirmacaoDoAceite;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.RegistroDeAcessos;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.texto.PythonTexto;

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
	private final AceitesDoCadastro aceites;
	private final ConfirmacaoDoAceite confirmacao;
	private final RegistroDeAcessos acessos;

	Verificacao(RepositorioDeCadastro repositorio, PropriedadesDaConta propriedades, Clock relogio, AceitesDoCadastro aceites,
			ConfirmacaoDoAceite confirmacao, RegistroDeAcessos acessos) {
		this.acessos = acessos;
		this.confirmacao = confirmacao;
		this.aceites = aceites;
		this.repositorio = repositorio;
		this.propriedades = propriedades;
		this.relogio = relogio;
	}

	/**
	 * Verifica o e-mail e cria a conta com a senha que <b>quem abriu o link</b> escolheu (a senha nunca é guardada no pré-cadastro: quem se cadastra com o e-mail de outra pessoa não escolhe
	 * a senha dela). {@code 422} se a senha não serve (tamanho ou igual ao login); vazio se o link não vale. O scrypt só roda depois de o link provar que vale.
	 */
	public Optional<ClienteVerificado> verificar(String token, String senha, List<AceitesDoCadastro.AceiteDoPedido> aceites, @Nullable String ip,
			@Nullable String agente) {
		int tamanho = PythonTexto.tamanho(senha);
		if (tamanho < RedefinicaoDeSenha.MINIMO_DA_SENHA || tamanho > RedefinicaoDeSenha.MAXIMO_DA_SENHA) {
			throw new ErroHttp(422,
					"A senha precisa ter de " + RedefinicaoDeSenha.MINIMO_DA_SENHA + " a " + RedefinicaoDeSenha.MAXIMO_DA_SENHA + " caracteres");
		}
		OffsetDateTime agora = OffsetDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		String aceitesJson = this.aceites.conferirEmJson(aceites, agora);
		if (!CodigoDeUsoUnico.formaValida(token)) {
			return Optional.empty();
		}
		String hashDoToken = CodigoDeUsoUnico.hash(token);
		var email = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.emailDaVerificacaoValida(hashDoToken, agora));
		if (email.isEmpty()) {
			return Optional.empty();
		}
		if (PythonTexto.casefold(PythonTexto.strip(senha)).equals(PythonTexto.casefold(email.get()))) {
			throw new ErroHttp(422, "A senha não pode ser igual ao login");
		}
		String senhaHash = SenhaScrypt.gerarHash(senha);
		try {
			var feito = ContextoDoCliente.naCamadaDaEquipe(
					() -> repositorio.verificar(hashDoToken, senhaHash, agora, propriedades.nichos().getFirst(), aceitesJson, ip, cortar(agente)));
			feito.ifPresent(v -> LOG.info("Pré-cadastro verificado: cliente {} pendente criado (usuário {})", v.clienteId(), v.usuarioId()));
			// A sessão que a rota emite em seguida é um acesso: o registro do Marco Civil (spec J, D4)
			feito.ifPresent(
					v -> ContextoDoCliente.executar(new IdDoCliente(v.clienteId()), () -> {
						acessos.registrar(v.usuarioId(), email.get(), ip == null ? "" : ip);
						// Quem verificou o e-mail e já entra com a sessão emitida entrou (spec U5, lote 7, U21d)
						try {
							repositorio.registrarEntrada(v.usuarioId(), agora);
						}
						catch (RuntimeException falha) {
							// A data da última entrada é informativa: a falha nunca cancela a verificação já feita
							LOG.warn("Último login do usuário {} não gravado ({})", v.usuarioId(), falha.getClass().getSimpleName());
						}
					}));
			feito.ifPresent(v -> confirmarOsAceites(v.clienteId(), v.usuarioId()));
			return feito.map(v -> new ClienteVerificado(v.clienteId(), v.usuarioId()));
		}
		catch (DuplicateKeyException emailJaVirouConta) {
			// Outro pré-cadastro do mesmo e-mail foi verificado antes: nada nasce, e este link não serve mais
			LOG.warn("Verificação recusada: o e-mail já virou conta");
			return Optional.empty();
		}
	}

	/** Os aceites que a função do banco gravou, confirmados por e-mail ao e-mail da conta (spec J, D2); uma falha aqui nunca desfaz a verificação. */
	private void confirmarOsAceites(long clienteId, long usuarioId) {
		try {
			ContextoDoCliente.executar(new IdDoCliente(clienteId), () -> {
				var ids = confirmacao.dosAceitesDoUsuario(usuarioId);
				confirmacao.confirmar(ids);
			});
		}
		catch (RuntimeException falhou) {
			LOG.warn("Confirmação dos aceites do cliente {} não preparada: {}", clienteId, falhou.getClass().getSimpleName());
		}
	}

	private static @Nullable String cortar(@Nullable String texto) {
		if (texto == null || texto.codePointCount(0, texto.length()) <= 300) {
			return texto;
		}
		return texto.substring(0, texto.offsetByCodePoints(0, 300));
	}
}
