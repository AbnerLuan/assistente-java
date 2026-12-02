package br.com.confirmia.assistente.numeros;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * {@code numero_do_perfil} e {@code falha_da_evolution} (rotas.py:1710-1716 e :1787-1788), num lugar comum: o
 * {@code /api/numeros} e o painel do atendimento (spec 14) usam as mesmas. Sem mudar o comportamento que já havia.
 */
@Component
public class NumerosDoPerfil {

	private static final Logger log = LoggerFactory.getLogger(NumerosDoPerfil.class);
	private static final String OUTRO_PERFIL = "A conexão deste número é do outro perfil: esta instalação não a opera";

	private final RepositorioDeNumeros repositorio;
	private final Perfil perfil;

	NumerosDoPerfil(RepositorioDeNumeros repositorio, Perfil perfil) {
		this.repositorio = repositorio;
		this.perfil = perfil;
	}

	/** O número, ou 404 {@code Número não encontrado}. */
	public Numero numeroExistente(long id) {
		return repositorio.achar(id).orElseThrow(() -> new ErroHttp(404, "Número não encontrado"));
	}

	/** O número, se existir (a raiz do módulo, para quem não pode tocar o banco dele). */
	public java.util.Optional<Numero> achar(long id) {
		return repositorio.achar(id);
	}

	/** O número ainda existe? */
	public boolean existe(long id) {
		return repositorio.achar(id).isPresent();
	}

	/** Como numeroExistente, mas 409 se a instância for do outro perfil: nada que toque a Evolution roda sobre ela. */
	public Numero numeroDoPerfil(long id, String acao) {
		Numero numero = numeroExistente(id);
		if (!perfil.daInstancia(numero.instancia())) {
			log.error("Instância {} é do outro perfil (o atendimento só opera {}*): {} ignorado", numero.instancia(),
					Perfil.PREFIXO_INSTANCIA_ATENDIMENTO, acao);
			throw new ErroHttp(409, OUTRO_PERFIL);
		}
		return numero;
	}

	/** O 502 {@code {"ok": false, "erro": <código>}} da falha da Evolution. */
	public static ResponseEntity<Falha502> resposta502(String codigo) {
		return ResponseEntity.status(HttpStatus.BAD_GATEWAY).contentType(MediaType.APPLICATION_JSON).body(Falha502.de(codigo));
	}
}
