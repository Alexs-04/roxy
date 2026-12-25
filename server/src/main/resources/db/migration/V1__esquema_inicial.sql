CREATE TABLE vendedor (
    id              uuid PRIMARY KEY,
    negocio         varchar(80)  NOT NULL,
    correo          varchar(254) NOT NULL UNIQUE,
    contrasena_hash text         NOT NULL,
    creado_en       timestamptz  NOT NULL,
    -- Aumenta con cada cambio. Incrementarla bloquea la fila, así que los cambios de un mismo
    -- vendedor se confirman en orden y la app nunca se salta uno al sincronizar.
    revision        bigint       NOT NULL
);

-- Solo se guarda el hash del token: una copia de la base no sirve para entrar a las cuentas.
CREATE TABLE sesion (
    token_hash  text PRIMARY KEY,
    vendedor_id uuid        NOT NULL REFERENCES vendedor ON DELETE CASCADE,
    expira_en   timestamptz NOT NULL
);
CREATE INDEX sesion_vendedor_idx ON sesion (vendedor_id);

-- El id solo es único por vendedor: el catálogo inicial usa los mismos ids para todos.
CREATE TABLE tipo_importe (
    vendedor_id         uuid        NOT NULL REFERENCES vendedor ON DELETE CASCADE,
    id                  uuid        NOT NULL,
    nombre              varchar(80) NOT NULL,
    categoria           varchar(20) NOT NULL,
    valor_centavos      bigint      NOT NULL CHECK (valor_centavos > 0),
    activo              boolean     NOT NULL,
    foto_actualizada_en timestamptz,
    revision            bigint      NOT NULL,
    PRIMARY KEY (vendedor_id, id)
);
CREATE INDEX tipo_importe_revision_idx ON tipo_importe (vendedor_id, revision);

CREATE TABLE foto_tipo_importe (
    vendedor_id     uuid        NOT NULL,
    tipo_importe_id uuid        NOT NULL,
    tipo_contenido  varchar(20) NOT NULL,
    contenido       bytea       NOT NULL,
    PRIMARY KEY (vendedor_id, tipo_importe_id),
    FOREIGN KEY (vendedor_id, tipo_importe_id) REFERENCES tipo_importe ON DELETE CASCADE
);

CREATE TABLE comprobante (
    id          uuid PRIMARY KEY,
    vendedor_id uuid        NOT NULL REFERENCES vendedor ON DELETE CASCADE,
    codigo      varchar(9)  NOT NULL,
    creado_en   timestamptz NOT NULL,
    vence_en    timestamptz,
    revision    bigint      NOT NULL,
    UNIQUE (vendedor_id, codigo),
    CHECK (vence_en > creado_en)
);
CREATE INDEX comprobante_revision_idx ON comprobante (vendedor_id, revision);

-- tipo_importe_id es informativo; nombre y valor son la copia que vale. La app solo puede cobrar
-- importes de su catálogo y los importes no se borran, así que no hace falta llave foránea.
CREATE TABLE renglon (
    comprobante_id  uuid        NOT NULL REFERENCES comprobante ON DELETE CASCADE,
    posicion        int         NOT NULL,
    tipo_importe_id uuid        NOT NULL,
    nombre          varchar(80) NOT NULL,
    valor_centavos  bigint      NOT NULL CHECK (valor_centavos > 0),
    cantidad        int         NOT NULL CHECK (cantidad > 0),
    PRIMARY KEY (comprobante_id, posicion)
);

CREATE TABLE devolucion (
    id             uuid PRIMARY KEY,
    comprobante_id uuid        NOT NULL REFERENCES comprobante ON DELETE CASCADE,
    devuelto_en    timestamptz NOT NULL
);
CREATE INDEX devolucion_comprobante_idx ON devolucion (comprobante_id);

CREATE TABLE pieza_devuelta (
    devolucion_id uuid NOT NULL REFERENCES devolucion ON DELETE CASCADE,
    posicion      int  NOT NULL,
    cantidad      int  NOT NULL CHECK (cantidad > 0),
    PRIMARY KEY (devolucion_id, posicion)
);
