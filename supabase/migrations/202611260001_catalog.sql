create table public.cars (
    id bigint generated always as identity primary key,
    make text not null check (btrim(make) <> ''),
    model text not null check (btrim(model) <> ''),
    daily_rate integer not null check (daily_rate > 0),
    transmission text not null check (btrim(transmission) <> ''),
    fuel text not null check (btrim(fuel) <> ''),
    seats integer not null check (seats > 0),
    pickup_address text not null check (btrim(pickup_address) <> ''),
    available boolean not null default true
);

alter table public.cars enable row level security;
revoke all on public.cars from public, anon, authenticated;
grant select on public.cars to authenticated;
create policy catalog_read_available on public.cars
    for select to authenticated using (available);

create function public.search_available_cars(search_query text, after_id bigint)
returns setof public.cars
language sql
stable
security invoker
set search_path = ''
as $$
    select car.*
    from public.cars as car
    where car.available and car.id > after_id
      and strpos(lower(car.make || ' ' || car.model), lower(btrim(search_query))) > 0
    order by car.id
    limit 100;
$$;

revoke all on function public.search_available_cars(text, bigint) from public, anon;
grant execute on function public.search_available_cars(text, bigint) to authenticated;
