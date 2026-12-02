create extension if not exists btree_gist with schema extensions;

alter table public.cars
    add column description text not null default '',
    add column daily_insurance integer not null default 300 check (daily_insurance >= 0),
    add column deposit integer not null default 11000 check (deposit >= 0);

create table public.car_favorites (
    user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    car_id bigint not null references public.cars(id) on delete cascade,
    primary key (user_id, car_id)
);
alter table public.car_favorites enable row level security;
revoke all on public.car_favorites from public, anon, authenticated;
grant select, delete on public.car_favorites to authenticated;
grant insert (car_id) on public.car_favorites to authenticated;
create policy favorites_read_own on public.car_favorites for select to authenticated
    using (user_id = (select auth.uid()));
create policy favorites_add_own on public.car_favorites for insert to authenticated
    with check (user_id = (select auth.uid()) and exists (
        select 1 from public.cars where id = car_id and available
    ));
create policy favorites_remove_own on public.car_favorites for delete to authenticated
    using (user_id = (select auth.uid()));

create table public.rental_bookings (
    id bigint generated always as identity primary key,
    user_id uuid not null references auth.users(id) on delete cascade,
    request_id uuid not null,
    car_id bigint not null references public.cars(id),
    make text not null,
    model text not null,
    pickup_address text not null,
    starts_on date not null,
    ends_on date not null check (ends_on > starts_on),
    daily_rate integer not null check (daily_rate > 0),
    daily_insurance integer not null check (daily_insurance >= 0),
    deposit integer not null check (deposit >= 0),
    driver_name text not null check (btrim(driver_name) <> ''),
    license_number text not null check (char_length(license_number) = 10),
    cancelled_at timestamptz,
    unique (user_id, request_id),
    exclude using gist (car_id with =, daterange(starts_on, ends_on, '[)') with &&)
        where (cancelled_at is null)
);
create index rental_bookings_owner_list on public.rental_bookings (user_id, id desc);

alter table public.rental_bookings enable row level security;
revoke all on public.rental_bookings from public, anon, authenticated;
grant select on public.rental_bookings to authenticated;
create policy bookings_read_own on public.rental_bookings for select to authenticated
    using (user_id = (select auth.uid()));

create function public.create_rental_booking(
    requested_car_id bigint,
    start_date date,
    end_date date,
    booking_request_id uuid,
    expected_daily_rate integer,
    expected_daily_insurance integer,
    expected_deposit integer,
    supplied_driver_name text default null,
    supplied_license_number text default null
)
returns bigint
language plpgsql
security definer
set search_path = ''
as $$
declare
    renter uuid := auth.uid();
    car public.cars%rowtype;
    booking_id bigint;
    driver_full_name text;
    driver_license text;
begin
    if renter is null then
        raise exception 'authentication_required' using errcode = '42501';
    end if;

    -- Serialize requests for a car, including a retry after the first response was lost.
    select * into car from public.cars where id = requested_car_id for update;
    select id into booking_id
        from public.rental_bookings
        where user_id = renter and request_id = booking_request_id
          and car_id = requested_car_id and starts_on = start_date and ends_on = end_date;
    if found then
        return booking_id;
    end if;

    if car.id is null or not car.available then
        raise exception 'car_unavailable' using errcode = 'P0001';
    end if;

    if start_date is null or end_date is null or booking_request_id is null
        or not isfinite(start_date) or not isfinite(end_date) or end_date <= start_date
        or (start_date + time '08:00') at time zone 'Europe/Moscow' <= statement_timestamp() then
        raise exception 'invalid_rental_dates' using errcode = '22023';
    end if;

    if car.daily_rate is distinct from expected_daily_rate
        or car.daily_insurance is distinct from expected_daily_insurance
        or car.deposit is distinct from expected_deposit then
        raise exception 'rental_price_changed' using errcode = 'P0001';
    end if;

    select concat_ws(' ', surname, first_name, nullif(patronymic, '')), license_number
        into driver_full_name, driver_license
        from public.profiles where id = renter;
    if not found then
        driver_full_name := btrim(supplied_driver_name);
        driver_license := btrim(supplied_license_number);
    end if;
    if driver_full_name is null or driver_full_name = '' or char_length(driver_full_name) > 160
        or driver_license is null or char_length(driver_license) <> 10 then
        raise exception 'invalid_rental_driver' using errcode = '22023';
    end if;

    insert into public.rental_bookings (
        user_id, request_id, car_id, make, model, pickup_address, starts_on, ends_on,
        daily_rate, daily_insurance, deposit, driver_name, license_number
    ) values (
        renter, booking_request_id, car.id, car.make, car.model, car.pickup_address, start_date, end_date,
        car.daily_rate, car.daily_insurance, car.deposit, driver_full_name, driver_license
    ) returning id into booking_id;
    return booking_id;
end;
$$;

create function public.cancel_rental_booking(booking_id bigint)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    renter uuid := auth.uid();
begin
    if renter is null then
        raise exception 'authentication_required' using errcode = '42501';
    end if;

    update public.rental_bookings
        set cancelled_at = statement_timestamp()
        where id = booking_id and user_id = renter and cancelled_at is null
          and (ends_on + time '08:00') at time zone 'Europe/Moscow' > statement_timestamp();
    if not found and not exists (
        select 1 from public.rental_bookings
        where id = booking_id and user_id = renter and cancelled_at is not null
    ) then
        raise exception 'booking_not_active' using errcode = 'P0001';
    end if;
end;
$$;

revoke all on function public.create_rental_booking(bigint, date, date, uuid, integer, integer, integer, text, text)
    from public, anon, authenticated;
grant execute on function public.create_rental_booking(bigint, date, date, uuid, integer, integer, integer, text, text)
    to authenticated;
revoke all on function public.cancel_rental_booking(bigint) from public, anon, authenticated;
grant execute on function public.cancel_rental_booking(bigint) to authenticated;
